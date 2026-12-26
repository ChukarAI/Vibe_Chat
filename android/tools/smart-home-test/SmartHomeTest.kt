import com.vibelocal.app.core.*
fun check(name: String, cond: Boolean) {
    println((if (cond) "PASS " else "FAIL ") + name)
    if (!cond) kotlin.system.exitProcess(1)
}
fun main() {
    check("url bare", normalizeHomeAssistantUrl("192.168.1.5:8123") == "http://192.168.1.5:8123")
    check("url api strip", normalizeHomeAssistantUrl("https://ha.example.com/api/") == "https://ha.example.com")
    check("url blank", normalizeHomeAssistantUrl(" ") == null)
    check("controllable", isControllableEntity("switch.kettle"))
    check("sensor not", !isControllableEntity("sensor.temp"))
    check("heating en", isHeatingAppliance(SmartHomeEntity("switch.plug_1", "off", "Kitchen Kettle")))
    check("heating fa", isHeatingAppliance(SmartHomeEntity("switch.plug_2", "off", "کتری آشپزخانه")))
    check("lamp not heating", !isHeatingAppliance(SmartHomeEntity("light.desk", "off", "Desk lamp")))
    check("autooff ok", validAutoOffMinutes(10))
    check("autooff missing", !validAutoOffMinutes(null))
    check("autooff too long", !validAutoOffMinutes(121))
    println("all smart-home checks passed")
}
