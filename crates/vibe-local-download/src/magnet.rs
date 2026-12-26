//! Magnet-link (BitTorrent v1) download source.
//!
//! Why: model publishers increasingly hand out magnet links as a
//! download route that does not depend on one host's account rules.
//! This is a deliberately light, download-only client: no async
//! runtime, no seeding/upload (phone data + battery), a handful of
//! peer connections, and the same weak-network contract as the HTTP
//! fetcher — verified pieces on disk are the state, a dead peer or
//! a dead network is a retry, never an error the user must act on
//! until a long run of attempts makes no progress.
//!
//! Integrity, in layers: the metadata fetched from peers (BEP 9)
//! must hash to the magnet's infohash; every piece must match its
//! SHA-1 in the metadata before it counts; and when the plan also
//! pins a SHA-256 (catalog / user-supplied), the finished file must
//! match it before success — same rule as the HTTP path.
//!
//! Peer discovery: `x.pe` peers from the link, UDP (BEP 15) and
//! HTTP(S) trackers from `tr=`, and a small DHT `get_peers` walk
//! (BEP 5) so trackerless magnets still work. Note the privacy
//! trade-off the UI states plainly: trackers, DHT nodes and peers
//! see the phone's IP address. Nothing else is sent — no account,
//! no token, no file list beyond the infohash being fetched.
//!
//! The partial lives beside the destination as `<name>.part`:
//! torrent pieces land at their offsets, so the file is sparse
//! until complete and must never be mistaken for a finished HTTP
//! partial. An existing plain partial at the destination (from the
//! HTTP source) is adopted as the `.part` and piece-verified, so
//! switching sources keeps every byte that provably belongs.

use std::collections::{HashMap, HashSet};
use std::fs::OpenOptions;
use std::io::{Read, Write};
use std::net::{SocketAddr, TcpStream, ToSocketAddrs, UdpSocket};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use sha1::{Digest as _, Sha1};

use crate::fetcher::{
    DownloadError, DownloadOptions, DownloadOutcome, DownloadSpec, ProgressCallback, Stage, hard,
    sleep_backoff, verify_path,
};

const BLOCK: u32 = 16 * 1024;
const PIPELINE: usize = 16;
const MAX_WORKERS: usize = 8;
const MAX_METADATA_BYTES: usize = 16 * 1024 * 1024;
const MAX_PIECE_LENGTH: u64 = 64 * 1024 * 1024;
const METADATA_PEER_TRIES: usize = 24;

// ---------------------------------------------------------------------------
// Magnet URI
// ---------------------------------------------------------------------------

#[derive(Debug, Clone)]
pub struct Magnet {
    pub info_hash: [u8; 20],
    pub name: Option<String>,
    pub trackers: Vec<String>,
    pub peers: Vec<SocketAddr>,
    pub exact_length: Option<u64>,
}

impl Magnet {
    pub fn info_hash_hex(&self) -> String {
        hex(&self.info_hash)
    }
}

pub fn parse_magnet(uri: &str) -> Result<Magnet, String> {
    let rest = uri
        .trim()
        .strip_prefix("magnet:?")
        .ok_or("not a magnet link")?;
    let mut info_hash: Option<[u8; 20]> = None;
    let mut name = None;
    let mut trackers = Vec::new();
    let mut peers = Vec::new();
    let mut exact_length = None;
    let mut saw_v2 = false;
    for pair in rest.split('&') {
        let Some((key, value)) = pair.split_once('=') else {
            continue;
        };
        let value = percent_decode(value);
        match key {
            "xt" => {
                let v = String::from_utf8_lossy(&value).to_string();
                if let Some(hash) = v.strip_prefix("urn:btih:") {
                    info_hash = Some(parse_info_hash(hash)?);
                } else if v.starts_with("urn:btmh:") {
                    saw_v2 = true;
                }
            }
            "dn" => {
                let n = String::from_utf8_lossy(&value).replace('+', " ");
                if !n.trim().is_empty() {
                    name = Some(n.trim().to_string());
                }
            }
            "tr" => {
                let t = String::from_utf8_lossy(&value).trim().to_string();
                if !t.is_empty() && !trackers.contains(&t) {
                    trackers.push(t);
                }
            }
            "x.pe" => {
                let p = String::from_utf8_lossy(&value).trim().to_string();
                if let Ok(addr) = p.parse::<SocketAddr>() {
                    peers.push(addr);
                }
            }
            "xl" => {
                exact_length = String::from_utf8_lossy(&value).trim().parse::<u64>().ok();
            }
            _ => {}
        }
    }
    match info_hash {
        Some(info_hash) => Ok(Magnet {
            info_hash,
            name,
            trackers,
            peers,
            exact_length,
        }),
        None if saw_v2 => {
            Err("this is a BitTorrent v2-only magnet link, which is not supported yet".into())
        }
        None => Err("magnet link has no torrent infohash (xt=urn:btih:…)".into()),
    }
}

fn parse_info_hash(s: &str) -> Result<[u8; 20], String> {
    let s = s.trim();
    if s.len() == 40 && s.bytes().all(|b| b.is_ascii_hexdigit()) {
        let mut out = [0u8; 20];
        for i in 0..20 {
            out[i] = u8::from_str_radix(&s[i * 2..i * 2 + 2], 16)
                .map_err(|_| "bad infohash in magnet link")?;
        }
        return Ok(out);
    }
    if s.len() == 32 {
        return base32_decode(s).ok_or_else(|| "bad infohash in magnet link".to_string());
    }
    Err("bad infohash in magnet link".into())
}

fn base32_decode(s: &str) -> Option<[u8; 20]> {
    let mut out = [0u8; 20];
    let mut buffer: u32 = 0;
    let mut bits = 0u32;
    let mut idx = 0usize;
    for c in s.bytes() {
        let v = match c.to_ascii_uppercase() {
            b'A'..=b'Z' => c.to_ascii_uppercase() - b'A',
            b'2'..=b'7' => c - b'2' + 26,
            _ => return None,
        } as u32;
        buffer = (buffer << 5) | v;
        bits += 5;
        if bits >= 8 {
            bits -= 8;
            if idx >= 20 {
                return None;
            }
            out[idx] = (buffer >> bits) as u8;
            idx += 1;
        }
    }
    (idx == 20).then_some(out)
}

fn percent_decode(s: &str) -> Vec<u8> {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%'
            && i + 2 < bytes.len()
            && let Ok(v) = u8::from_str_radix(&s[i + 1..i + 3], 16)
        {
            out.push(v);
            i += 3;
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    out
}

fn percent_encode(bytes: &[u8]) -> String {
    let mut out = String::new();
    for b in bytes {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(*b as char)
            }
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

// ---------------------------------------------------------------------------
// Bencode
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq)]
enum BValue {
    Int(i64),
    Bytes(Vec<u8>),
    List(Vec<BValue>),
    Dict(Vec<(Vec<u8>, BValue)>),
}

impl BValue {
    fn get(&self, key: &str) -> Option<&BValue> {
        match self {
            BValue::Dict(entries) => entries
                .iter()
                .find(|(k, _)| k == key.as_bytes())
                .map(|(_, v)| v),
            _ => None,
        }
    }
    fn as_int(&self) -> Option<i64> {
        match self {
            BValue::Int(n) => Some(*n),
            _ => None,
        }
    }
    fn as_bytes(&self) -> Option<&[u8]> {
        match self {
            BValue::Bytes(b) => Some(b),
            _ => None,
        }
    }
    fn as_list(&self) -> Option<&[BValue]> {
        match self {
            BValue::List(l) => Some(l),
            _ => None,
        }
    }
}

fn parse_bencode(data: &[u8]) -> Option<(BValue, usize)> {
    parse_bencode_at(data, 0, 0)
}

fn parse_bencode_at(data: &[u8], pos: usize, depth: u32) -> Option<(BValue, usize)> {
    if depth > 64 || pos >= data.len() {
        return None;
    }
    match data[pos] {
        b'i' => {
            let end = data[pos..].iter().position(|b| *b == b'e')? + pos;
            let text = std::str::from_utf8(&data[pos + 1..end]).ok()?;
            if text.is_empty() || (text.len() > 1 && text.starts_with('0')) {
                return None;
            }
            Some((BValue::Int(text.parse().ok()?), end + 1))
        }
        b'l' | b'd' => {
            let is_dict = data[pos] == b'd';
            let mut cur = pos + 1;
            let mut items = Vec::new();
            let mut entries = Vec::new();
            loop {
                if cur >= data.len() {
                    return None;
                }
                if data[cur] == b'e' {
                    cur += 1;
                    break;
                }
                if is_dict {
                    let (key, next) = parse_bencode_at(data, cur, depth + 1)?;
                    let BValue::Bytes(key) = key else {
                        return None;
                    };
                    let (value, next) = parse_bencode_at(data, next, depth + 1)?;
                    entries.push((key, value));
                    cur = next;
                } else {
                    let (value, next) = parse_bencode_at(data, cur, depth + 1)?;
                    items.push(value);
                    cur = next;
                }
            }
            Some((
                if is_dict {
                    BValue::Dict(entries)
                } else {
                    BValue::List(items)
                },
                cur,
            ))
        }
        b'0'..=b'9' => {
            let colon = data[pos..].iter().position(|b| *b == b':')? + pos;
            let len: usize = std::str::from_utf8(&data[pos..colon]).ok()?.parse().ok()?;
            let start = colon + 1;
            let end = start.checked_add(len)?;
            if end > data.len() {
                return None;
            }
            Some((BValue::Bytes(data[start..end].to_vec()), end))
        }
        _ => None,
    }
}

fn bencode(value: &BValue) -> Vec<u8> {
    let mut out = Vec::new();
    bencode_into(value, &mut out);
    out
}

fn bencode_into(value: &BValue, out: &mut Vec<u8>) {
    match value {
        BValue::Int(n) => out.extend_from_slice(format!("i{n}e").as_bytes()),
        BValue::Bytes(b) => {
            out.extend_from_slice(format!("{}:", b.len()).as_bytes());
            out.extend_from_slice(b);
        }
        BValue::List(items) => {
            out.push(b'l');
            for item in items {
                bencode_into(item, out);
            }
            out.push(b'e');
        }
        BValue::Dict(entries) => {
            out.push(b'd');
            let mut sorted: Vec<_> = entries.iter().collect();
            sorted.sort_by(|a, b| a.0.cmp(&b.0));
            for (key, value) in sorted {
                bencode_into(&BValue::Bytes(key.clone()), out);
                bencode_into(value, out);
            }
            out.push(b'e');
        }
    }
}

// ---------------------------------------------------------------------------
// Torrent metadata (the info dict)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone)]
struct TorrentFile {
    path: String,
    length: u64,
    offset: u64,
}

#[derive(Debug, Clone)]
struct TorrentInfo {
    #[allow(dead_code)] // kept for diagnostics / future file naming
    name: String,
    piece_length: u64,
    pieces: Vec<[u8; 20]>,
    files: Vec<TorrentFile>,
    total_length: u64,
}

impl TorrentInfo {
    fn parse(info_bytes: &[u8], info_hash: &[u8; 20]) -> Result<TorrentInfo, String> {
        let digest: [u8; 20] = Sha1::digest(info_bytes).into();
        if &digest != info_hash {
            return Err("torrent metadata does not match the magnet infohash".into());
        }
        let (value, used) = parse_bencode(info_bytes).ok_or("unreadable torrent metadata")?;
        if used != info_bytes.len() {
            return Err("unreadable torrent metadata".into());
        }
        let name = value
            .get("name")
            .and_then(BValue::as_bytes)
            .map(|b| String::from_utf8_lossy(b).to_string())
            .unwrap_or_default();
        let piece_length = value
            .get("piece length")
            .and_then(BValue::as_int)
            .filter(|n| *n > 0 && (*n as u64) <= MAX_PIECE_LENGTH)
            .ok_or("torrent has an unusable piece length")? as u64;
        let pieces_raw = value
            .get("pieces")
            .and_then(BValue::as_bytes)
            .ok_or("torrent metadata has no piece hashes")?;
        if pieces_raw.is_empty() || pieces_raw.len() % 20 != 0 {
            return Err("torrent metadata has malformed piece hashes".into());
        }
        let pieces: Vec<[u8; 20]> = pieces_raw.as_chunks::<20>().0.to_vec();
        let mut files = Vec::new();
        let mut offset: u64 = 0;
        if let Some(length) = value.get("length").and_then(BValue::as_int) {
            if length <= 0 {
                return Err("torrent file is empty".into());
            }
            files.push(TorrentFile {
                path: name.clone(),
                length: length as u64,
                offset: 0,
            });
            offset = length as u64;
        } else if let Some(list) = value.get("files").and_then(BValue::as_list) {
            for entry in list {
                let length = entry
                    .get("length")
                    .and_then(BValue::as_int)
                    .filter(|n| *n >= 0)
                    .ok_or("torrent file list is malformed")? as u64;
                let parts = entry
                    .get("path")
                    .and_then(BValue::as_list)
                    .ok_or("torrent file list is malformed")?;
                let mut path_parts = Vec::new();
                for part in parts {
                    let part = part
                        .as_bytes()
                        .map(|b| String::from_utf8_lossy(b).to_string())
                        .ok_or("torrent file list is malformed")?;
                    if part.is_empty() || part == "." || part == ".." || part.contains('/') {
                        return Err("torrent file list has an unsafe path".into());
                    }
                    path_parts.push(part);
                }
                if path_parts.is_empty() {
                    return Err("torrent file list is malformed".into());
                }
                files.push(TorrentFile {
                    path: path_parts.join("/"),
                    length,
                    offset,
                });
                offset = offset
                    .checked_add(length)
                    .ok_or("torrent is implausibly large")?;
            }
        } else {
            return Err("torrent metadata lists no files".into());
        }
        if offset == 0 {
            return Err("torrent is empty".into());
        }
        let expected_pieces = offset.div_ceil(piece_length) as usize;
        if pieces.len() != expected_pieces {
            return Err("torrent piece hashes do not cover its files".into());
        }
        Ok(TorrentInfo {
            name,
            piece_length,
            pieces,
            files,
            total_length: offset,
        })
    }

    fn piece_len(&self, index: usize) -> u64 {
        let start = index as u64 * self.piece_length;
        self.piece_length.min(self.total_length - start)
    }

    /// The file this download wants: exact destination filename,
    /// else the largest `.gguf`, else the only/largest file.
    fn select_file(&self, dest: &Path) -> &TorrentFile {
        let wanted = dest
            .file_name()
            .map(|n| n.to_string_lossy().to_lowercase())
            .unwrap_or_default();
        if let Some(file) = self.files.iter().find(|f| {
            f.path
                .rsplit('/')
                .next()
                .map(|b| b.to_lowercase() == wanted)
                .unwrap_or(false)
        }) {
            return file;
        }
        if let Some(file) = self
            .files
            .iter()
            .filter(|f| f.path.to_lowercase().ends_with(".gguf"))
            .max_by_key(|f| f.length)
        {
            return file;
        }
        self.files.iter().max_by_key(|f| f.length).unwrap()
    }
}

// ---------------------------------------------------------------------------
// Peer wire protocol
// ---------------------------------------------------------------------------

fn our_peer_id() -> [u8; 20] {
    let seed = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0)
        ^ (std::process::id() as u64).wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let mut id = [0u8; 20];
    id[..8].copy_from_slice(b"-VC1000-");
    let mut x = seed.max(1);
    for byte in &mut id[8..] {
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        *byte = b"0123456789abcdefghijklmnopqrstuvwxyz"[(x % 36) as usize];
    }
    id
}

struct Peer {
    stream: TcpStream,
    bitfield: Vec<u8>,
    choked: bool,
    interested_sent: bool,
    ut_metadata: Option<u8>,
    metadata_size: Option<usize>,
    metadata_pieces: HashMap<usize, Vec<u8>>,
}

impl Peer {
    fn connect(
        addr: SocketAddr,
        info_hash: &[u8; 20],
        peer_id: &[u8; 20],
        options: &DownloadOptions,
    ) -> Result<Peer, String> {
        let stream =
            TcpStream::connect_timeout(&addr, options.connect_timeout.min(Duration::from_secs(8)))
                .map_err(|e| format!("connect {addr}: {e}"))?;
        stream
            .set_read_timeout(Some(options.read_timeout.max(Duration::from_secs(5))))
            .ok();
        stream.set_write_timeout(Some(Duration::from_secs(10))).ok();
        stream.set_nodelay(true).ok();
        let mut peer = Peer {
            stream,
            bitfield: Vec::new(),
            choked: true,
            interested_sent: false,
            ut_metadata: None,
            metadata_size: None,
            metadata_pieces: HashMap::new(),
        };
        let mut handshake = Vec::with_capacity(68);
        handshake.push(19u8);
        handshake.extend_from_slice(b"BitTorrent protocol");
        let mut reserved = [0u8; 8];
        reserved[5] |= 0x10; // BEP 10 extension protocol
        handshake.extend_from_slice(&reserved);
        handshake.extend_from_slice(info_hash);
        handshake.extend_from_slice(peer_id);
        peer.stream
            .write_all(&handshake)
            .map_err(|e| format!("handshake {addr}: {e}"))?;
        let mut reply = [0u8; 68];
        peer.stream
            .read_exact(&mut reply)
            .map_err(|e| format!("handshake {addr}: {e}"))?;
        if reply[0] != 19 || &reply[1..20] != b"BitTorrent protocol" || &reply[28..48] != info_hash
        {
            return Err(format!("{addr} is not serving this torrent"));
        }
        if reply[25] & 0x10 != 0 {
            // Extended handshake: we accept ut_metadata as id 1.
            let dict = BValue::Dict(vec![(
                b"m".to_vec(),
                BValue::Dict(vec![(b"ut_metadata".to_vec(), BValue::Int(1))]),
            )]);
            let mut payload = vec![0u8];
            payload.extend_from_slice(&bencode(&dict));
            peer.send_message(20, &payload)?;
        }
        Ok(peer)
    }

    fn send_message(&mut self, id: u8, payload: &[u8]) -> Result<(), String> {
        let mut frame = Vec::with_capacity(5 + payload.len());
        frame.extend_from_slice(&((payload.len() + 1) as u32).to_be_bytes());
        frame.push(id);
        frame.extend_from_slice(payload);
        self.stream
            .write_all(&frame)
            .map_err(|e| format!("peer write: {e}"))
    }

    /// Read one message and fold it into peer state. Returns the
    /// raw (id, payload) for callers that need piece data.
    fn read_message(&mut self) -> Result<Option<(u8, Vec<u8>)>, String> {
        let mut len_buf = [0u8; 4];
        self.stream
            .read_exact(&mut len_buf)
            .map_err(|e| format!("peer read: {e}"))?;
        let len = u32::from_be_bytes(len_buf) as usize;
        if len == 0 {
            return Ok(None); // keepalive
        }
        if len > 2 * 1024 * 1024 {
            return Err("peer sent an implausible message".into());
        }
        let mut body = vec![0u8; len];
        self.stream
            .read_exact(&mut body)
            .map_err(|e| format!("peer read: {e}"))?;
        let (id, payload) = (body[0], body[1..].to_vec());
        self.handle(id, &payload);
        Ok(Some((id, payload)))
    }

    fn handle(&mut self, id: u8, payload: &[u8]) {
        match id {
            0 => self.choked = true,
            1 => self.choked = false,
            4 if payload.len() == 4 => {
                let index = u32::from_be_bytes(payload.try_into().unwrap()) as usize;
                let byte = index / 8;
                if byte >= self.bitfield.len() {
                    self.bitfield.resize(byte + 1, 0);
                }
                self.bitfield[byte] |= 0x80 >> (index % 8);
            }
            5 => self.bitfield = payload.to_vec(),
            20 if !payload.is_empty() => self.handle_extended(payload),
            _ => {}
        }
    }

    fn handle_extended(&mut self, payload: &[u8]) {
        let ext_id = payload[0];
        if ext_id == 0 {
            // Extended handshake.
            if let Some((dict, _)) = parse_bencode(&payload[1..]) {
                self.ut_metadata = dict
                    .get("m")
                    .and_then(|m| m.get("ut_metadata"))
                    .and_then(BValue::as_int)
                    .filter(|n| *n > 0 && *n < 256)
                    .map(|n| n as u8);
                self.metadata_size = dict
                    .get("metadata_size")
                    .and_then(BValue::as_int)
                    .filter(|n| *n > 0 && (*n as usize) <= MAX_METADATA_BYTES)
                    .map(|n| n as usize);
            }
        } else if ext_id == 1 {
            // ut_metadata message addressed to our id 1: a bencoded
            // header dict followed by raw metadata bytes (data).
            if let Some((dict, used)) = parse_bencode(&payload[1..])
                && dict.get("msg_type").and_then(BValue::as_int) == Some(1)
                && let Some(piece) = dict.get("piece").and_then(BValue::as_int)
                && piece >= 0
            {
                let data = payload[1 + used..].to_vec();
                if !data.is_empty() && data.len() <= BLOCK as usize {
                    self.metadata_pieces.insert(piece as usize, data);
                }
            }
        }
    }

    fn has_piece(&self, index: usize) -> bool {
        self.bitfield
            .get(index / 8)
            .map(|b| b & (0x80 >> (index % 8)) != 0)
            .unwrap_or(false)
    }

    /// BEP 9 metadata fetch. `Ok(None)` = this peer cannot serve it.
    fn fetch_metadata(
        &mut self,
        cancel: &AtomicBool,
        deadline: Instant,
    ) -> Result<Option<Vec<u8>>, String> {
        // Wait briefly for the extended handshake.
        while self.ut_metadata.is_none() || self.metadata_size.is_none() {
            if cancel.load(Ordering::Relaxed) || Instant::now() > deadline {
                return Ok(None);
            }
            self.read_message()?;
        }
        let (Some(ut), Some(size)) = (self.ut_metadata, self.metadata_size) else {
            return Ok(None);
        };
        let count = size.div_ceil(BLOCK as usize);
        let mut requested: HashSet<usize> = HashSet::new();
        while self.metadata_pieces.len() < count {
            if cancel.load(Ordering::Relaxed) {
                return Ok(None);
            }
            if Instant::now() > deadline {
                return Err("metadata fetch timed out".into());
            }
            for piece in 0..count {
                if requested.len() >= PIPELINE {
                    break;
                }
                if !self.metadata_pieces.contains_key(&piece) && !requested.contains(&piece) {
                    let dict = BValue::Dict(vec![
                        (b"msg_type".to_vec(), BValue::Int(0)),
                        (b"piece".to_vec(), BValue::Int(piece as i64)),
                    ]);
                    let mut payload = vec![ut];
                    payload.extend_from_slice(&bencode(&dict));
                    self.send_message(20, &payload)?;
                    requested.insert(piece);
                }
            }
            let before = self.metadata_pieces.len();
            self.read_message()?;
            if self.metadata_pieces.len() > before {
                requested.retain(|p| !self.metadata_pieces.contains_key(p));
            }
        }
        let mut info = Vec::with_capacity(size);
        for piece in 0..count {
            info.extend_from_slice(&self.metadata_pieces[&piece]);
        }
        info.truncate(size);
        Ok(Some(info))
    }

    fn ensure_unchoked(&mut self, cancel: &AtomicBool, deadline: Instant) -> Result<(), String> {
        if !self.interested_sent {
            self.send_message(2, &[])?;
            self.interested_sent = true;
        }
        while self.choked {
            if cancel.load(Ordering::Relaxed) {
                return Err("cancelled".into());
            }
            if Instant::now() > deadline {
                return Err("peer kept us choked".into());
            }
            self.read_message()?;
        }
        Ok(())
    }

    /// Download one piece with pipelined block requests.
    fn download_piece(
        &mut self,
        info: &TorrentInfo,
        index: usize,
        cancel: &AtomicBool,
    ) -> Result<Vec<u8>, String> {
        let piece_len = info.piece_len(index) as u32;
        let mut data = vec![0u8; piece_len as usize];
        let mut received = vec![false; piece_len.div_ceil(BLOCK) as usize];
        let mut outstanding: HashMap<u32, u32> = HashMap::new();
        let mut next_begin: u32 = 0;
        let deadline =
            Instant::now() + Duration::from_secs(60 + (piece_len as u64 / (16 * 1024)).min(600));
        while received.iter().any(|r| !r) {
            if cancel.load(Ordering::Relaxed) {
                return Err("cancelled".into());
            }
            if Instant::now() > deadline {
                return Err("piece download timed out".into());
            }
            while outstanding.len() < PIPELINE && next_begin < piece_len {
                let len = BLOCK.min(piece_len - next_begin);
                let mut payload = Vec::with_capacity(12);
                payload.extend_from_slice(&(index as u32).to_be_bytes());
                payload.extend_from_slice(&next_begin.to_be_bytes());
                payload.extend_from_slice(&len.to_be_bytes());
                self.send_message(6, &payload)?;
                outstanding.insert(next_begin, len);
                next_begin += len;
            }
            let Some((id, payload)) = self.read_message()? else {
                continue;
            };
            match id {
                0 => return Err("peer choked us mid-piece".into()),
                7 => {
                    if payload.len() < 8 {
                        return Err("peer sent a malformed block".into());
                    }
                    let got_index = u32::from_be_bytes(payload[0..4].try_into().unwrap()) as usize;
                    let begin = u32::from_be_bytes(payload[4..8].try_into().unwrap());
                    let block = &payload[8..];
                    if got_index != index || outstanding.get(&begin) != Some(&(block.len() as u32))
                    {
                        continue; // stray/duplicate block; ignore
                    }
                    outstanding.remove(&begin);
                    data[begin as usize..begin as usize + block.len()].copy_from_slice(block);
                    received[(begin / BLOCK) as usize] = true;
                }
                _ => {}
            }
        }
        let digest: [u8; 20] = Sha1::digest(&data).into();
        if digest != info.pieces[index] {
            return Err(format!("piece {index} failed its hash check"));
        }
        Ok(data)
    }
}

// ---------------------------------------------------------------------------
// Peer discovery: trackers + DHT
// ---------------------------------------------------------------------------

fn compact_peers(bytes: &[u8]) -> Vec<SocketAddr> {
    bytes
        .as_chunks::<6>()
        .0
        .iter()
        .filter_map(|c| {
            let ip = std::net::Ipv4Addr::new(c[0], c[1], c[2], c[3]);
            let port = u16::from_be_bytes([c[4], c[5]]);
            (port != 0).then(|| SocketAddr::from((ip, port)))
        })
        .collect()
}

fn http_tracker_peers(
    tracker: &str,
    magnet: &Magnet,
    peer_id: &[u8; 20],
    left: u64,
) -> Vec<SocketAddr> {
    let sep = if tracker.contains('?') { '&' } else { '?' };
    let url = format!(
        "{tracker}{sep}info_hash={}&peer_id={}&port=6881&uploaded=0&downloaded=0&left={left}&compact=1&event=started&numwant=100",
        percent_encode(&magnet.info_hash),
        percent_encode(peer_id),
    );
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(6))
        .timeout_read(Duration::from_secs(8))
        .build();
    let Ok(resp) = agent.get(&url).call() else {
        return Vec::new();
    };
    let mut body = Vec::new();
    if resp
        .into_reader()
        .take(1024 * 1024)
        .read_to_end(&mut body)
        .is_err()
    {
        return Vec::new();
    }
    let Some((value, _)) = parse_bencode(&body) else {
        return Vec::new();
    };
    match value.get("peers") {
        Some(BValue::Bytes(bytes)) => compact_peers(bytes),
        Some(BValue::List(list)) => list
            .iter()
            .filter_map(|entry| {
                let ip = entry.get("ip").and_then(BValue::as_bytes)?;
                let ip = String::from_utf8_lossy(ip).to_string();
                let port = entry.get("port").and_then(BValue::as_int)?;
                format!("{ip}:{port}").parse::<SocketAddr>().ok()
            })
            .collect(),
        _ => Vec::new(),
    }
}

fn udp_tracker_peers(
    tracker: &str,
    magnet: &Magnet,
    peer_id: &[u8; 20],
    left: u64,
) -> Vec<SocketAddr> {
    let Some(rest) = tracker.strip_prefix("udp://") else {
        return Vec::new();
    };
    let hostport = rest.split('/').next().unwrap_or(rest);
    let hostport = if hostport.contains(':') {
        hostport.to_string()
    } else {
        format!("{hostport}:6969")
    };
    let Some(addr) = hostport.to_socket_addrs().ok().and_then(|mut a| a.next()) else {
        return Vec::new();
    };
    let Ok(socket) = UdpSocket::bind("0.0.0.0:0") else {
        return Vec::new();
    };
    socket.set_read_timeout(Some(Duration::from_secs(5))).ok();
    let transaction: u32 = 0x5643_0001;
    let mut connect = Vec::with_capacity(16);
    connect.extend_from_slice(&0x0000_0417_2710_1980u64.to_be_bytes());
    connect.extend_from_slice(&0u32.to_be_bytes());
    connect.extend_from_slice(&transaction.to_be_bytes());
    let mut buf = [0u8; 2048];
    let mut connection_id: Option<u64> = None;
    for _ in 0..2 {
        if socket.send_to(&connect, addr).is_err() {
            return Vec::new();
        }
        if let Ok((n, _)) = socket.recv_from(&mut buf)
            && n >= 16
            && u32::from_be_bytes(buf[0..4].try_into().unwrap()) == 0
            && u32::from_be_bytes(buf[4..8].try_into().unwrap()) == transaction
        {
            connection_id = Some(u64::from_be_bytes(buf[8..16].try_into().unwrap()));
            break;
        }
    }
    let Some(connection_id) = connection_id else {
        return Vec::new();
    };
    let mut announce = Vec::with_capacity(98);
    announce.extend_from_slice(&connection_id.to_be_bytes());
    announce.extend_from_slice(&1u32.to_be_bytes()); // announce
    announce.extend_from_slice(&transaction.to_be_bytes());
    announce.extend_from_slice(&magnet.info_hash);
    announce.extend_from_slice(peer_id);
    announce.extend_from_slice(&0u64.to_be_bytes()); // downloaded
    announce.extend_from_slice(&left.to_be_bytes());
    announce.extend_from_slice(&0u64.to_be_bytes()); // uploaded
    announce.extend_from_slice(&2u32.to_be_bytes()); // event started
    announce.extend_from_slice(&0u32.to_be_bytes()); // ip
    announce.extend_from_slice(&transaction.to_be_bytes()); // key
    announce.extend_from_slice(&100i32.to_be_bytes()); // numwant
    announce.extend_from_slice(&6881u16.to_be_bytes());
    for _ in 0..2 {
        if socket.send_to(&announce, addr).is_err() {
            return Vec::new();
        }
        if let Ok((n, _)) = socket.recv_from(&mut buf)
            && n >= 20
            && u32::from_be_bytes(buf[0..4].try_into().unwrap()) == 1
            && u32::from_be_bytes(buf[4..8].try_into().unwrap()) == transaction
        {
            return compact_peers(&buf[20..n]);
        }
    }
    Vec::new()
}

fn dht_query(
    socket: &UdpSocket,
    addr: SocketAddr,
    our_id: &[u8; 20],
    info_hash: &[u8; 20],
    transaction: u16,
) -> Option<BValue> {
    let msg = BValue::Dict(vec![
        (
            b"t".to_vec(),
            BValue::Bytes(transaction.to_be_bytes().to_vec()),
        ),
        (b"y".to_vec(), BValue::Bytes(b"q".to_vec())),
        (b"q".to_vec(), BValue::Bytes(b"get_peers".to_vec())),
        (
            b"a".to_vec(),
            BValue::Dict(vec![
                (b"id".to_vec(), BValue::Bytes(our_id.to_vec())),
                (b"info_hash".to_vec(), BValue::Bytes(info_hash.to_vec())),
            ]),
        ),
    ]);
    socket.send_to(&bencode(&msg), addr).ok()?;
    let mut buf = [0u8; 8192];
    let deadline = Instant::now() + Duration::from_secs(3);
    while Instant::now() < deadline {
        let (n, from) = socket.recv_from(&mut buf).ok()?;
        if from != addr {
            continue;
        }
        let (value, _) = parse_bencode(&buf[..n])?;
        if value.get("t").and_then(BValue::as_bytes) == Some(&transaction.to_be_bytes()[..]) {
            return value.get("r").cloned();
        }
    }
    None
}

fn xor_distance(a: &[u8; 20], b: &[u8; 20]) -> [u8; 20] {
    let mut out = [0u8; 20];
    for i in 0..20 {
        out[i] = a[i] ^ b[i];
    }
    out
}

/// Small BEP 5 walk: bootstrap, then iteratively query the closest
/// known nodes for peers. Bounded (<= 32 queries) and best-effort.
fn dht_peers(magnet: &Magnet, cancel: &AtomicBool) -> Vec<SocketAddr> {
    let our_id = our_peer_id();
    let mut candidates: Vec<([u8; 20], SocketAddr)> = Vec::new();
    for host in [
        "router.bittorrent.com:6881",
        "dht.transmissionbt.com:6881",
        "router.utorrent.com:6881",
        "dht.libtorrent.org:25401",
    ] {
        if let Ok(addrs) = host.to_socket_addrs() {
            for addr in addrs {
                if addr.is_ipv4() {
                    candidates.push((magnet.info_hash, addr));
                }
            }
        }
    }
    let mut peers: Vec<SocketAddr> = Vec::new();
    let mut queried: HashSet<SocketAddr> = HashSet::new();
    let mut queries = 0usize;
    while queries < 32 && peers.len() < 50 && !cancel.load(Ordering::Relaxed) {
        candidates.sort_by_key(|(id, _)| xor_distance(id, &magnet.info_hash));
        candidates.dedup_by_key(|(_, addr)| *addr);
        let batch: Vec<SocketAddr> = candidates
            .iter()
            .map(|(_, addr)| *addr)
            .filter(|addr| !queried.contains(addr))
            .take(8)
            .collect();
        if batch.is_empty() {
            break;
        }
        for addr in &batch {
            queried.insert(*addr);
        }
        queries += batch.len();
        let results: Vec<Option<BValue>> = std::thread::scope(|scope| {
            let handles: Vec<_> = batch
                .iter()
                .enumerate()
                .map(|(i, addr)| {
                    let our_id = &our_id;
                    let info_hash = &magnet.info_hash;
                    scope.spawn(move || {
                        let socket = UdpSocket::bind("0.0.0.0:0").ok()?;
                        socket.set_read_timeout(Some(Duration::from_secs(3))).ok();
                        dht_query(&socket, *addr, our_id, info_hash, 0x1000 + i as u16)
                    })
                })
                .collect();
            handles
                .into_iter()
                .map(|h| h.join().ok().flatten())
                .collect()
        });
        for result in results.into_iter().flatten() {
            if let Some(values) = result.get("values").and_then(BValue::as_list) {
                for value in values {
                    if let Some(bytes) = value.as_bytes() {
                        peers.extend(compact_peers(bytes));
                    }
                }
            }
            if let Some(nodes) = result.get("nodes").and_then(BValue::as_bytes) {
                for chunk in nodes.as_chunks::<26>().0 {
                    let id: [u8; 20] = chunk[0..20].try_into().unwrap();
                    let ip = std::net::Ipv4Addr::new(chunk[20], chunk[21], chunk[22], chunk[23]);
                    let port = u16::from_be_bytes([chunk[24], chunk[25]]);
                    if port != 0 {
                        candidates.push((id, SocketAddr::from((ip, port))));
                    }
                }
            }
        }
        peers.sort();
        peers.dedup();
    }
    peers
}

fn discover_peers(
    magnet: &Magnet,
    peer_id: &[u8; 20],
    left: u64,
    cancel: &AtomicBool,
) -> Vec<SocketAddr> {
    let mut peers: Vec<SocketAddr> = magnet.peers.clone();
    for tracker in &magnet.trackers {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        if tracker.starts_with("udp://") {
            peers.extend(udp_tracker_peers(tracker, magnet, peer_id, left));
        } else if tracker.starts_with("http://") || tracker.starts_with("https://") {
            peers.extend(http_tracker_peers(tracker, magnet, peer_id, left));
        }
    }
    peers.sort();
    peers.dedup();
    if peers.len() < 10 && !cancel.load(Ordering::Relaxed) {
        peers.extend(dht_peers(magnet, cancel));
        peers.sort();
        peers.dedup();
    }
    // Rotate so retries do not hammer the same dead peers first.
    if peers.len() > 1 {
        let seed = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.subsec_nanos() as usize)
            .unwrap_or(0);
        let shift = seed % peers.len();
        peers.rotate_left(shift);
    }
    peers.truncate(200);
    peers
}

// ---------------------------------------------------------------------------
// Download orchestration
// ---------------------------------------------------------------------------

struct Shared {
    verified: Vec<bool>,
    claimed: Vec<bool>,
    verified_selected_bytes: u64,
}

fn part_path(dest: &Path) -> PathBuf {
    let mut name = dest.as_os_str().to_os_string();
    name.push(".part");
    PathBuf::from(name)
}

fn selected_piece_range(info: &TorrentInfo, file: &TorrentFile) -> (usize, usize) {
    let first = (file.offset / info.piece_length) as usize;
    let last = ((file.offset + file.length.saturating_sub(1)) / info.piece_length) as usize;
    (first, last)
}

/// Bytes of `piece` that belong to the selected file, and where
/// they land in the destination: (piece_start, dest_start, len).
fn piece_slice(info: &TorrentInfo, file: &TorrentFile, piece: usize) -> (u64, u64, u64) {
    let piece_start = piece as u64 * info.piece_length;
    let piece_end = piece_start + info.piece_len(piece);
    let start = piece_start.max(file.offset);
    let end = piece_end.min(file.offset + file.length);
    (start - piece_start, start - file.offset, end - start)
}

fn scan_verified(info: &TorrentInfo, file: &TorrentFile, part: &Path) -> (Vec<bool>, u64) {
    let mut verified = vec![false; info.pieces.len()];
    let mut bytes = 0u64;
    let Ok(mut handle) = std::fs::File::open(part) else {
        return (verified, 0);
    };
    let file_len = handle.metadata().map(|m| m.len()).unwrap_or(0);
    let (first, last) = selected_piece_range(info, file);
    for piece in first..=last {
        let (skip, dest_start, len) = piece_slice(info, file, piece);
        // Only pieces fully inside the selected file can be proven
        // from the partial alone; boundary pieces are refetched.
        if skip != 0 || len != info.piece_len(piece) || dest_start + len > file_len {
            continue;
        }
        use std::io::{Seek, SeekFrom};
        if handle.seek(SeekFrom::Start(dest_start)).is_err() {
            break;
        }
        let mut data = vec![0u8; len as usize];
        if handle.read_exact(&mut data).is_err() {
            continue;
        }
        let digest: [u8; 20] = Sha1::digest(&data).into();
        if digest == info.pieces[piece] {
            verified[piece] = true;
            bytes += len;
        }
    }
    (verified, bytes)
}

pub fn download_magnet(
    spec: &DownloadSpec,
    options: &DownloadOptions,
    cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
) -> Result<DownloadOutcome, DownloadError> {
    let magnet = parse_magnet(&spec.url).map_err(hard)?;
    if let Some(parent) = spec.dest.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| hard(format!("cannot create download folder: {e}")))?;
    }
    let part = part_path(&spec.dest);
    // Adopt an HTTP partial as the torrent partial (piece scan
    // proves which bytes belong); never the other way round.
    if !part.exists() && spec.dest.exists() {
        let _ = std::fs::rename(&spec.dest, &part);
    }
    let resumed_from = std::fs::metadata(&part)
        .map(|m| m.len())
        .unwrap_or(0)
        .min(spec.expected_size.unwrap_or(u64::MAX));
    let peer_id = our_peer_id();
    let total_hint = spec.expected_size.unwrap_or(0);
    report(progress, 0, total_hint, Stage::FindingPeers, 0);

    let mut info: Option<TorrentInfo> = None;
    let mut shared: Option<Arc<Mutex<Shared>>> = None;
    let mut selected: Option<TorrentFile> = None;
    let mut attempt: u32 = 0;
    let mut stalled_attempts: u32 = 0;
    let mut last_verified: u64 = 0;
    let mut last_why = "no peers found".to_string();

    loop {
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }
        attempt += 1;
        let left = match (&info, &selected, &shared) {
            (Some(_), Some(file), Some(shared)) => file
                .length
                .saturating_sub(shared.lock().unwrap().verified_selected_bytes),
            _ => spec.expected_size.or(magnet.exact_length).unwrap_or(1),
        };
        report(
            progress,
            last_verified,
            selected.as_ref().map(|f| f.length).unwrap_or(total_hint),
            Stage::FindingPeers,
            attempt,
        );
        let peers = discover_peers(&magnet, &peer_id, left, cancel);
        if cancel.load(Ordering::Relaxed) {
            return Err(DownloadError::Cancelled);
        }

        // Metadata first (once), from any peer that serves it.
        let mut seed_peer: Option<Peer> = None;
        if info.is_none() {
            if peers.is_empty() {
                last_why = "no peers found for this magnet link".into();
            }
            for addr in peers.iter().take(METADATA_PEER_TRIES) {
                if cancel.load(Ordering::Relaxed) {
                    return Err(DownloadError::Cancelled);
                }
                let Ok(mut peer) = Peer::connect(*addr, &magnet.info_hash, &peer_id, options)
                else {
                    continue;
                };
                let deadline = Instant::now() + Duration::from_secs(30);
                match peer.fetch_metadata(cancel, deadline) {
                    Ok(Some(info_bytes)) => {
                        match TorrentInfo::parse(&info_bytes, &magnet.info_hash) {
                            Ok(parsed) => {
                                info = Some(parsed);
                                seed_peer = Some(peer);
                                break;
                            }
                            Err(why) => {
                                last_why = why;
                            }
                        }
                    }
                    Ok(None) => {
                        last_why = "peers did not serve torrent metadata".into();
                    }
                    Err(why) => last_why = why,
                }
            }
            if let Some(parsed) = &info {
                let file = parsed.select_file(&spec.dest).clone();
                if let Some(expected) = spec.expected_size
                    && expected != file.length
                {
                    return Err(hard(format!(
                        "magnet file is {} bytes, plan expects {expected}; not downloading a different revision",
                        file.length
                    )));
                }
                let (verified, bytes) = scan_verified(parsed, &file, &part);
                last_verified = bytes;
                shared = Some(Arc::new(Mutex::new(Shared {
                    verified,
                    claimed: vec![false; parsed.pieces.len()],
                    verified_selected_bytes: bytes,
                })));
                selected = Some(file);
            }
        }

        if let (Some(parsed), Some(file), Some(shared)) = (&info, &selected, &shared) {
            let (first, last) = selected_piece_range(parsed, file);
            let complete = {
                let guard = shared.lock().unwrap();
                (first..=last).all(|p| guard.verified[p])
            };
            let peers_empty = peers.is_empty();
            if !complete && !peers_empty {
                run_workers(
                    parsed, file, shared, &part, peers, seed_peer, &magnet, &peer_id, options,
                    cancel, progress, attempt,
                );
                if cancel.load(Ordering::Relaxed) {
                    return Err(DownloadError::Cancelled);
                }
            }
            let (complete, verified_bytes) = {
                let guard = shared.lock().unwrap();
                (
                    (first..=last).all(|p| guard.verified[p]),
                    guard.verified_selected_bytes,
                )
            };
            if complete {
                // Trim any adopted-partial tail, verify SHA-256 when
                // pinned, then move into place.
                {
                    let handle = OpenOptions::new()
                        .write(true)
                        .create(true)
                        .truncate(false)
                        .open(&part)
                        .map_err(|e| hard(format!("cannot open partial file: {e}")))?;
                    handle
                        .set_len(file.length)
                        .map_err(|e| hard(format!("cannot finish partial file: {e}")))?;
                    handle.sync_data().ok();
                }
                verify_path(&part, spec, progress)?;
                std::fs::rename(&part, &spec.dest)
                    .map_err(|e| hard(format!("cannot move downloaded file into place: {e}")))?;
                report(
                    progress,
                    file.length,
                    file.length,
                    Stage::Downloading,
                    attempt,
                );
                return Ok(DownloadOutcome {
                    bytes: file.length,
                    attempts: attempt,
                    resumed_from,
                });
            }
            let gained = verified_bytes.saturating_sub(last_verified);
            last_verified = verified_bytes;
            if gained >= 1024 * 1024 {
                stalled_attempts = 0;
            } else {
                stalled_attempts += 1;
                if peers_empty {
                    last_why = "no peers found for this magnet link".into();
                } else if last_why.is_empty() {
                    last_why = "peers stopped serving pieces".into();
                }
            }
        } else {
            stalled_attempts += 1;
        }

        if stalled_attempts >= options.max_stalled_attempts {
            return Err(DownloadError::Exhausted {
                message: format!(
                    "magnet download kept failing ({last_why}); partial file kept for resume"
                ),
                attempts: attempt,
            });
        }
        report(
            progress,
            last_verified,
            selected.as_ref().map(|f| f.length).unwrap_or(total_hint),
            Stage::Retrying,
            attempt,
        );
        sleep_backoff(options, stalled_attempts, None, cancel)?;
    }
}

#[allow(clippy::too_many_arguments)]
fn run_workers(
    info: &TorrentInfo,
    file: &TorrentFile,
    shared: &Arc<Mutex<Shared>>,
    part: &Path,
    peers: Vec<SocketAddr>,
    seed_peer: Option<Peer>,
    magnet: &Magnet,
    peer_id: &[u8; 20],
    options: &DownloadOptions,
    cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
    attempt: u32,
) {
    let (first, last) = selected_piece_range(info, file);
    let internal_cancel = Arc::new(AtomicBool::new(false));
    let peer_queue = Arc::new(Mutex::new(peers.into_iter()));
    let seed_peer = Arc::new(Mutex::new(seed_peer));
    std::thread::scope(|scope| {
        let mut handles = Vec::new();
        for _ in 0..MAX_WORKERS {
            let shared = shared.clone();
            let peer_queue = peer_queue.clone();
            let seed_peer = seed_peer.clone();
            let internal_cancel = internal_cancel.clone();
            handles.push(scope.spawn(move || {
                loop {
                    if cancel.load(Ordering::Relaxed) || internal_cancel.load(Ordering::Relaxed) {
                        return;
                    }
                    {
                        let guard = shared.lock().unwrap();
                        if (first..=last).all(|p| guard.verified[p]) {
                            return;
                        }
                    }
                    let mut peer = match seed_peer.lock().unwrap().take() {
                        Some(peer) => peer,
                        None => {
                            let addr = peer_queue.lock().unwrap().next();
                            let Some(addr) = addr else { return };
                            match Peer::connect(addr, &magnet.info_hash, peer_id, options) {
                                Ok(peer) => peer,
                                Err(_) => continue,
                            }
                        }
                    };
                    // Give the bitfield a moment to arrive, then
                    // ask to download.
                    let deadline = Instant::now() + Duration::from_secs(20);
                    if peer.ensure_unchoked(cancel, deadline).is_err() {
                        continue;
                    }
                    worker_loop(
                        &mut peer,
                        info,
                        file,
                        &shared,
                        part,
                        first,
                        last,
                        cancel,
                        &internal_cancel,
                        progress,
                        attempt,
                    );
                }
            }));
        }
        for handle in handles {
            let _ = handle.join();
        }
    });
}

/// Positional write without seeking the shared handle: `write_all_at`
/// on Unix, `seek_write` loop on Windows, cloned-handle seek elsewhere.
fn write_all_at(file: &std::fs::File, buf: &[u8], offset: u64) -> std::io::Result<()> {
    #[cfg(unix)]
    {
        use std::os::unix::fs::FileExt;
        file.write_all_at(buf, offset)
    }
    #[cfg(windows)]
    {
        use std::os::windows::fs::FileExt;
        let mut written = 0usize;
        while written < buf.len() {
            let n = file.seek_write(&buf[written..], offset + written as u64)?;
            if n == 0 {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::WriteZero,
                    "seek_write wrote zero bytes",
                ));
            }
            written += n;
        }
        Ok(())
    }
    #[cfg(not(any(unix, windows)))]
    {
        use std::io::{Seek, SeekFrom, Write};
        let mut handle = file.try_clone()?;
        handle.seek(SeekFrom::Start(offset))?;
        handle.write_all(buf)
    }
}

#[allow(clippy::too_many_arguments)]
fn worker_loop(
    peer: &mut Peer,
    info: &TorrentInfo,
    file: &TorrentFile,
    shared: &Arc<Mutex<Shared>>,
    part: &Path,
    first: usize,
    last: usize,
    cancel: &AtomicBool,
    internal_cancel: &AtomicBool,
    progress: Option<&ProgressCallback>,
    attempt: u32,
) {
    let Ok(handle) = OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(part)
    else {
        return;
    };
    loop {
        if cancel.load(Ordering::Relaxed) || internal_cancel.load(Ordering::Relaxed) {
            return;
        }
        // Claim the first unverified, unclaimed piece this peer has.
        let claim = {
            let mut guard = shared.lock().unwrap();
            if (first..=last).all(|p| guard.verified[p]) {
                return;
            }
            let claim = (first..=last)
                .find(|p| !guard.verified[*p] && !guard.claimed[*p] && peer.has_piece(*p));
            if let Some(piece) = claim {
                guard.claimed[piece] = true;
            }
            claim
        };
        let Some(piece) = claim else {
            // Nothing for this peer right now (its bitfield may
            // still be filling via have messages). Wait briefly,
            // then give the connection back.
            let mut progressed = false;
            if !cancel.load(Ordering::Relaxed) {
                peer.stream
                    .set_read_timeout(Some(Duration::from_millis(500)))
                    .ok();
                progressed = peer.read_message().is_ok();
            }
            peer.stream
                .set_read_timeout(Some(Duration::from_secs(15)))
                .ok();
            if !progressed {
                return;
            }
            continue;
        };
        match peer.download_piece(info, piece, cancel) {
            Ok(data) => {
                let (skip, dest_start, len) = piece_slice(info, file, piece);
                let slice = &data[skip as usize..(skip + len) as usize];
                if write_all_at(&handle, slice, dest_start).is_err() {
                    shared.lock().unwrap().claimed[piece] = false;
                    return;
                }
                handle.sync_data().ok();
                let verified_bytes = {
                    let mut guard = shared.lock().unwrap();
                    guard.verified[piece] = true;
                    guard.claimed[piece] = false;
                    guard.verified_selected_bytes += len;
                    guard.verified_selected_bytes
                };
                if let Some(cb) = progress
                    && !cb(verified_bytes, file.length, Stage::Downloading, attempt)
                {
                    internal_cancel.store(true, Ordering::Relaxed);
                    return;
                }
            }
            Err(_) => {
                shared.lock().unwrap().claimed[piece] = false;
                return; // dead/choking peer: next connection
            }
        }
    }
}

fn report(progress: Option<&ProgressCallback>, done: u64, total: u64, stage: Stage, attempt: u32) {
    if let Some(cb) = progress {
        cb(done, total, stage, attempt);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::fetcher::{DownloadSpec, download};
    use sha2::Sha256;
    use std::net::TcpListener;

    fn test_body() -> Vec<u8> {
        (0..200_000u32).map(|i| (i % 251) as u8).collect()
    }

    fn info_dict(data: &[u8], piece_length: u64, name: &str) -> Vec<u8> {
        let pieces: Vec<u8> = data
            .chunks(piece_length as usize)
            .flat_map(|chunk| Sha1::digest(chunk).to_vec())
            .collect();
        bencode(&BValue::Dict(vec![
            (b"name".to_vec(), BValue::Bytes(name.as_bytes().to_vec())),
            (b"piece length".to_vec(), BValue::Int(piece_length as i64)),
            (b"pieces".to_vec(), BValue::Bytes(pieces)),
            (b"length".to_vec(), BValue::Int(data.len() as i64)),
        ]))
    }

    #[test]
    fn parses_magnet_variants() {
        let hash = "0123456789abcdef0123456789abcdef01234567";
        let magnet = parse_magnet(&format!(
            "magnet:?xt=urn:btih:{hash}&dn=Model%20Q4_K_M.gguf&tr=udp%3A%2F%2Ftracker.example%3A6969%2Fannounce&tr=https%3A%2F%2Ftracker.example%2Fannounce&x.pe=127.0.0.1%3A6881&xl=1234"
        ))
        .unwrap();
        assert_eq!(magnet.info_hash_hex(), hash);
        assert_eq!(magnet.name.as_deref(), Some("Model Q4_K_M.gguf"));
        assert_eq!(magnet.trackers.len(), 2);
        assert_eq!(magnet.peers.len(), 1);
        assert_eq!(magnet.exact_length, Some(1234));
        assert!(parse_magnet("magnet:?dn=no-hash").is_err());
        assert!(parse_magnet("https://example.com/x").is_err());
    }

    #[test]
    fn parses_base32_infohash() {
        // 20 zero bytes base32-encode to 32 'A's.
        let magnet = parse_magnet(&format!("magnet:?xt=urn:btih:{}", "A".repeat(32))).unwrap();
        assert_eq!(magnet.info_hash, [0u8; 20]);
    }

    /// Fake peer: serves BEP 9 metadata + pieces for one file.
    fn serve_peer(
        data: Vec<u8>,
        info: Vec<u8>,
        info_hash: [u8; 20],
        requested: Arc<Mutex<Vec<usize>>>,
    ) -> SocketAddr {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                let Ok(mut stream) = stream else { break };
                let data = data.clone();
                let info = info.clone();
                let requested = requested.clone();
                std::thread::spawn(move || {
                    let mut handshake = [0u8; 68];
                    if stream.read_exact(&mut handshake).is_err() {
                        return;
                    }
                    let mut reply = Vec::with_capacity(68);
                    reply.push(19u8);
                    reply.extend_from_slice(b"BitTorrent protocol");
                    let mut reserved = [0u8; 8];
                    reserved[5] |= 0x10;
                    reply.extend_from_slice(&reserved);
                    reply.extend_from_slice(&info_hash);
                    reply.extend_from_slice(b"-TESTPEER-0000000001");
                    if stream.write_all(&reply).is_err() {
                        return;
                    }
                    let piece_count = data.len().div_ceil(65536);
                    let mut bitfield = vec![0u8; piece_count.div_ceil(8)];
                    for i in 0..piece_count {
                        bitfield[i / 8] |= 0x80 >> (i % 8);
                    }
                    let send = |stream: &mut TcpStream, id: u8, payload: &[u8]| -> bool {
                        let mut frame = Vec::new();
                        frame.extend_from_slice(&((payload.len() + 1) as u32).to_be_bytes());
                        frame.push(id);
                        frame.extend_from_slice(payload);
                        stream.write_all(&frame).is_ok()
                    };
                    if !send(&mut stream, 5, &bitfield) {
                        return;
                    }
                    loop {
                        let mut len_buf = [0u8; 4];
                        if stream.read_exact(&mut len_buf).is_err() {
                            return;
                        }
                        let len = u32::from_be_bytes(len_buf) as usize;
                        if len == 0 {
                            continue;
                        }
                        let mut body = vec![0u8; len];
                        if stream.read_exact(&mut body).is_err() {
                            return;
                        }
                        let (id, payload) = (body[0], &body[1..]);
                        match id {
                            20 if !payload.is_empty() && payload[0] == 0 => {
                                // Extended handshake: offer
                                // ut_metadata id 7 + size.
                                let dict = BValue::Dict(vec![
                                    (
                                        b"m".to_vec(),
                                        BValue::Dict(vec![(
                                            b"ut_metadata".to_vec(),
                                            BValue::Int(7),
                                        )]),
                                    ),
                                    (b"metadata_size".to_vec(), BValue::Int(info.len() as i64)),
                                ]);
                                let mut p = vec![0u8];
                                p.extend_from_slice(&bencode(&dict));
                                if !send(&mut stream, 20, &p) {
                                    return;
                                }
                            }
                            20 if !payload.is_empty() && payload[0] == 7 => {
                                let Some((dict, _)) = parse_bencode(&payload[1..]) else {
                                    return;
                                };
                                let piece = dict.get("piece").and_then(BValue::as_int).unwrap_or(0)
                                    as usize;
                                let start = piece * BLOCK as usize;
                                let end = (start + BLOCK as usize).min(info.len());
                                let header = BValue::Dict(vec![
                                    (b"msg_type".to_vec(), BValue::Int(1)),
                                    (b"piece".to_vec(), BValue::Int(piece as i64)),
                                    (b"total_size".to_vec(), BValue::Int(info.len() as i64)),
                                ]);
                                let mut p = vec![1u8]; // client's ut_metadata id
                                p.extend_from_slice(&bencode(&header));
                                p.extend_from_slice(&info[start..end]);
                                if !send(&mut stream, 20, &p) {
                                    return;
                                }
                            }
                            2 => {
                                if !send(&mut stream, 1, &[]) {
                                    return;
                                }
                            }
                            6 if payload.len() == 12 => {
                                let index =
                                    u32::from_be_bytes(payload[0..4].try_into().unwrap()) as usize;
                                let begin =
                                    u32::from_be_bytes(payload[4..8].try_into().unwrap()) as usize;
                                let length =
                                    u32::from_be_bytes(payload[8..12].try_into().unwrap()) as usize;
                                requested.lock().unwrap().push(index);
                                let start = index * 65536 + begin;
                                let mut p = Vec::new();
                                p.extend_from_slice(&(index as u32).to_be_bytes());
                                p.extend_from_slice(&(begin as u32).to_be_bytes());
                                p.extend_from_slice(&data[start..start + length]);
                                if !send(&mut stream, 7, &p) {
                                    return;
                                }
                            }
                            _ => {}
                        }
                    }
                });
            }
        });
        addr
    }

    fn fast_options() -> DownloadOptions {
        DownloadOptions {
            connect_timeout: Duration::from_secs(2),
            read_timeout: Duration::from_secs(5),
            window: Duration::from_secs(5),
            min_window_bytes: 1024,
            max_stalled_attempts: 3,
            backoff_base: Duration::from_millis(10),
            backoff_max: Duration::from_millis(50),
            max_redirects: 5,
        }
    }

    #[test]
    fn magnet_end_to_end_with_sha256() {
        let data = test_body();
        let info = info_dict(&data, 65536, "model.gguf");
        let info_hash: [u8; 20] = Sha1::digest(&info).into();
        let requested = Arc::new(Mutex::new(Vec::new()));
        let addr = serve_peer(data.clone(), info, info_hash, requested.clone());
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("model.gguf");
        let spec = DownloadSpec {
            url: format!(
                "magnet:?xt=urn:btih:{}&dn=model.gguf&x.pe={}",
                hex(&info_hash),
                percent_encode(addr.to_string().as_bytes())
            ),
            dest: dest.clone(),
            expected_size: Some(data.len() as u64),
            sha256: Some(hex(&<Sha256 as sha2::Digest>::digest(&data))),
            headers: vec![],
        };
        let outcome = download(&spec, &fast_options(), &AtomicBool::new(false), None).unwrap();
        assert_eq!(outcome.bytes, data.len() as u64);
        assert_eq!(std::fs::read(&dest).unwrap(), data);
        assert!(!part_path(&dest).exists());
    }

    #[test]
    fn magnet_resume_skips_verified_pieces() {
        let data = test_body();
        let info = info_dict(&data, 65536, "model.gguf");
        let info_hash: [u8; 20] = Sha1::digest(&info).into();
        let requested = Arc::new(Mutex::new(Vec::new()));
        let addr = serve_peer(data.clone(), info, info_hash, requested.clone());
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("model.gguf");
        // Partial with piece 0 intact, rest garbage.
        let mut partial = vec![0xEEu8; data.len()];
        partial[..65536].copy_from_slice(&data[..65536]);
        std::fs::write(part_path(&dest), &partial).unwrap();
        let spec = DownloadSpec {
            url: format!(
                "magnet:?xt=urn:btih:{}&x.pe={}",
                hex(&info_hash),
                percent_encode(addr.to_string().as_bytes())
            ),
            dest: dest.clone(),
            expected_size: Some(data.len() as u64),
            sha256: Some(hex(&<Sha256 as sha2::Digest>::digest(&data))),
            headers: vec![],
        };
        download(&spec, &fast_options(), &AtomicBool::new(false), None).unwrap();
        assert_eq!(std::fs::read(&dest).unwrap(), data);
        assert!(
            !requested.lock().unwrap().contains(&0),
            "verified piece 0 must not be refetched"
        );
    }

    #[test]
    fn magnet_sha256_mismatch_deletes_partial() {
        let data = test_body();
        let info = info_dict(&data, 65536, "model.gguf");
        let info_hash: [u8; 20] = Sha1::digest(&info).into();
        let addr = serve_peer(
            data.clone(),
            info,
            info_hash,
            Arc::new(Mutex::new(Vec::new())),
        );
        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("model.gguf");
        let spec = DownloadSpec {
            url: format!(
                "magnet:?xt=urn:btih:{}&x.pe={}",
                hex(&info_hash),
                percent_encode(addr.to_string().as_bytes())
            ),
            dest: dest.clone(),
            expected_size: Some(data.len() as u64),
            sha256: Some("00".repeat(32)),
            headers: vec![],
        };
        match download(&spec, &fast_options(), &AtomicBool::new(false), None) {
            Err(DownloadError::Hard {
                hash_mismatch: true,
                ..
            }) => {}
            other => panic!("expected hash mismatch, got {other:?}"),
        }
        assert!(!dest.exists());
        assert!(!part_path(&dest).exists());
    }
}
