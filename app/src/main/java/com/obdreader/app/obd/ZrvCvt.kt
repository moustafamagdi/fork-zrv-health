package com.obdreader.app.obd

/** Same TCM address, pacing and byte offset as the verified Honda diagnostic. */
object ZrvCvt {
    private val probe = ZrvProbe.PROBES.single { it.id == "cvt_temp" }
    private val reading = EnhancedReadings.ALL.single { it.id == "honda.trans_temp" && it.request == probe.request }
    data class Reply(val degrees: Double? = null, val refused: Boolean = false, val retry: Boolean = false)

    suspend fun read(protocol: String?, extended: Boolean, attempt: Int,
                     send: suspend (List<Pair<String,Long>>, List<String>) -> List<List<String>>): Reply {
        val switch = if (extended) null else ModuleScan.protocolSwitch(protocol) ?: return Reply()
        val setup = listOfNotNull(switch?.first) + ZrvProbe.setupCommands(requireNotNull(probe.target), attempt)
        val restore = ZrvProbe.restoreCommands(CarCoverage.defaultHeader(protocol)) + listOfNotNull(switch?.second)
        val lines = send(setup.map { it to 1500L } + (probe.request to 6000L), restore).lastOrNull().orEmpty()
        val result = ZrvProbe.classify(probe, lines)
        if (result.status != ZrvProbe.Status.OK)
            return Reply(refused = ZrvProbe.isSecurityRefusal(result), retry = ZrvProbe.worthRetry(result))
        val data = ElmParser.extractData(lines, probe.replyHeader) ?: return Reply()
        if (data.size < probe.minDataBytes) return Reply(retry = true)
        return Reply(reading.decode(data))
    }
}
