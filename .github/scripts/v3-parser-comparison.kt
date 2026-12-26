package zrvcomparison

import com.github.eltonvs.obd.command.ObdRawResponse
import com.github.eltonvs.obd.command.engine.RPMCommand
import com.obdreader.app.obd.ElmParser
import kotlin.test.Test

class RealParserComparison {
    @Test fun compareIdenticalFixtures() {
        val cases = linkedMapOf(
            "valid" to "41 0C 1A F8",
            "odd_truncated" to "410C1AF",
            "conflicting_ecus" to "410C1AF8\r410C1BF8",
            "embedded_header" to "4120410C1AF8",
            "duplicate_equal" to "410C1AF8\r410C1AF8",
            "extra_byte" to "410C1AF800",
        )
        cases.forEach { (name,raw) ->
            val alternate = runCatching { RPMCommand().handleResponse(ObdRawResponse(raw,10)).value }.getOrElse { "REJECT:${it.javaClass.simpleName}" }
            val ours = ElmParser.extractLive(ElmParser.cleanLines(raw,"010C"),"410C",2)
                ?.let { ((it[0]*256+it[1])/4.0).toString() } ?: "UNAVAILABLE"
            println("$name upstream=$alternate v3=$ours")
        }
    }
}
