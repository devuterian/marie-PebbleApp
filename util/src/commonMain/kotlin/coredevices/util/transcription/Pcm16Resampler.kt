package coredevices.util.transcription

internal fun resamplePcm16(input: ByteArray, inputRate: Int, outputRate: Int): ByteArray {
    if (inputRate == outputRate) return input

    val inputSamples = input.size / 2
    val outputSamples = (inputSamples.toLong() * outputRate / inputRate).toInt()
    if (inputSamples == 1) return ByteArray(outputSamples * 2) { input[it % 2] }
    val output = ByteArray(outputSamples * 2)

    for (i in 0 until outputSamples) {
        val srcPos = i.toDouble() * (inputSamples - 1) / (outputSamples - 1).coerceAtLeast(1)
        val srcIndex = srcPos.toInt().coerceIn(0, inputSamples - 2)
        val frac = srcPos - srcIndex

        val s0 = readPcm16Sample(input, srcIndex)
        val s1 = readPcm16Sample(input, srcIndex + 1)
        val interpolated = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)

        output[i * 2] = (interpolated and 0xFF).toByte()
        output[i * 2 + 1] = (interpolated shr 8).toByte()
    }
    return output
}

private fun readPcm16Sample(data: ByteArray, sampleIndex: Int): Double {
    val byteIndex = sampleIndex * 2
    val value = (data[byteIndex].toInt() and 0xFF) or (data[byteIndex + 1].toInt() shl 8)
    return value.toShort().toDouble()
}
