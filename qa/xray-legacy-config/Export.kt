package com.v2ray.ang.ui.main
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.io.File
fun main(args: Array<String>) {
    val input = JsonParser.parseString(File(args[0]).readText()).asJsonArray
    for (item in input) {
        val row = item.asJsonObject
        val outbound = row.getAsJsonObject("config")
        val prepared = NoraLegacyCustomConfig.prepare("""{"outbounds":[$outbound]}""")
        check(prepared is NoraLegacyCustomConfig.Ready && prepared.converted == 1)
        row.add("config", prepared.value.getAsJsonArray("outbounds")[0])
    }
    File(args[1]).writeText(input.toString())
}
