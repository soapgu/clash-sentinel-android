package com.soapgu.clashsentinel.data.subscription

/**
 * 代表端口均匀抽样器（与 clash-network-test/clash-entry-ip.sh 的 select_ports 算法一致）：
 * - 当去重排序后的端口总数 <= samplePortCount 时返回全部端口；
 * - 否则按等距索引 floor(i * (n - 1) / (w - 1)) 均匀抽取 samplePortCount 个端口；
 * - 若配置了 forcedSamplePort 且存在于候选端口中但未被抽中，则将其纳入并替换最后一个非强制样本端口。
 */
object PortSampler {

    fun sample(
        ports: Collection<Int>,
        samplePortCount: Int,
        forcedSamplePort: Int? = null,
    ): List<Int> {
        require(samplePortCount >= 1) { "抽样端口数必须大于等于 1" }
        val sorted = ports.filter { it in 1..65535 }.distinct().sorted()
        val n = sorted.size
        if (n <= samplePortCount) return sorted

        val selectedIndices = linkedSetOf<Int>()
        if (samplePortCount == 1) {
            selectedIndices.add(0)
        } else {
            for (i in 0 until samplePortCount) {
                val idx = (i * (n - 1)) / (samplePortCount - 1)
                selectedIndices.add(idx)
            }
        }

        if (forcedSamplePort != null) {
            val forcedIdx = sorted.indexOf(forcedSamplePort)
            if (forcedIdx >= 0 && forcedIdx !in selectedIndices) {
                val indexToRemove = selectedIndices.maxOrNull()
                if (indexToRemove != null) {
                    selectedIndices.remove(indexToRemove)
                }
                selectedIndices.add(forcedIdx)
            }
        }

        return selectedIndices.sorted().map { sorted[it] }
    }
}
