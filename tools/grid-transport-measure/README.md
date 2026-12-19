# Vibe Grid transport measurement — phone + PC

Goal: replace the BLE/Wi-Fi estimates with measured numbers on the real
devices (Nothing Phone 2a + PC) before locking the routing threshold.

## What is measured

Payload sizes that decide routing: 2 KB (text), 200 KB (typical 1024px
image), 700 KB (proposed crossover), 1 MiB (BLE cap, Wi-Fi only in the
test). Wi-Fi: 3 runs per size. BLE: 1 run per size (slow), total time
including on-demand connect — that is the user-visible cost.
Battery % is logged at start/end; it will not move in one run, so for
energy repeat the whole test 5 times back-to-back per transport and
compare the drop, phone unplugged, screen on, same brightness.

## Steps

1. PC, Wi-Fi: `python pc_companion.py wifi --log wifi.csv`
   It prints the PC IP. Phone and PC on the same home Wi-Fi.
2. Phone: Grid → Transport test → enter the PC IP → Run.
   (Needs the next authorized build; the card is local-only until then.)
3. PC, BLE: `pip install bless`, then `python pc_companion.py ble --log ble.csv`
   Phone: Grid → Nearby → Scan → select the PC → confirm pairing code →
   Transport test → Run (leave the IP empty to skip Wi-Fi, or keep it
   to measure both in one pass).
4. Repeat BLE once with music playing over Bluetooth headphones —
   that is the A2DP contention case.
5. Copy the phone log into `phone.csv`, then:
   `python analyze.py phone.csv wifi.csv ble.csv`

## Conditions to record with the numbers

Distance phone↔PC, same room or through a wall, music on/off,
battery start/end, phone temperature if it feels warm. A number
without conditions does not lock a threshold.

## Known limits

- BLE PC mode uses `bless` and is experimental per OS. If the PC does
  not appear in the phone scan, measure BLE phone↔phone instead and
  say so in the results — do not present it as phone↔PC.
- One BLE run per size is a first pass; if a size looks like an
  outlier, rerun the test rather than averaging it away.
