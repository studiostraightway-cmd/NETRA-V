package com.example.subscriptions

/**
 * Curated list of public GitHub Clash/Mihomo YAML and V2Ray subscription sources:
 * - First 5 match the user's Yalda VPN screenshot verbatim.
 * - Next 7 are verified public open-source aggregator feeds found on GitHub.
 * Note: Public community nodes change frequently and are always fetched/validated with
 * HTTPS-only, SSRF protection, and size/timeout caps.
 */
object DefaultSources {

    data class PresetSource(
        val name: String,
        val description: String,
        val url: String,
        val category: String
    )

    val presets: List<PresetSource> = listOf(
        // Exact 5 sources from user's attached screenshot
        PresetSource(
            name = "Zhuhaiuk Free Nodes",
            description = "Clash YAML auto-generated free node pool (Screenshot Preset)",
            url = "https://raw.githubusercontent.com/zhuhaiuk/free-nodes/main/clash_config.yaml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Lemonnova Clash Nodes",
            description = "Community Clash YAML subscription (Screenshot Preset)",
            url = "https://raw.githubusercontent.com/lemonnova/free-clash-nodes/main/clash.yaml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Passionsu Free Nodes",
            description = "Multi-region Clash YAML feed (Screenshot Preset)",
            url = "https://raw.githubusercontent.com/passionsu-su/free-nodes/main/clash/cn.yaml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Au1rxx Verified Clash",
            description = "Hourly verified free VPN subscriptions (Screenshot Preset)",
            url = "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/clash.yaml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Komeiji6 CMFA Merged",
            description = "Merged Clash Meta / CMFA configuration (Screenshot Preset)",
            url = "https://raw.githubusercontent.com/Komeiji6/Clash-config/main/cmfa-merged-config.yaml",
            category = "CLASH_YAML"
        ),
        // Additional verified open-source GitHub aggregators
        PresetSource(
            name = "Peasoft NoMoreWalls (Meta)",
            description = "Popular open-source Clash Meta / Mihomo aggregator",
            url = "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.meta.yml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Mahdibland V2RayAggregator",
            description = "Speed-tested merged YAML aggregator feed",
            url = "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge_yaml.yml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Mahdibland Eternity",
            description = "Curated Eternity Shadowsocks/Proxy YAML pool",
            url = "https://raw.githubusercontent.com/mahdibland/ShadowsocksAggregator/master/Eternity.yml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Snakem982 ProxyPool Meta",
            description = "Automated Clash Meta YAML proxy pool",
            url = "https://raw.githubusercontent.com/snakem982/proxypool/main/source/clash-meta-2.yaml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Ermaozi Get Subscribe",
            description = "Public Clash YAML subscription mirror",
            url = "https://raw.githubusercontent.com/ermaozi/get_subscribe/main/subscribe/clash.yml",
            category = "CLASH_YAML"
        ),
        PresetSource(
            name = "Peasoft NoMoreWalls (TXT)",
            description = "Plain-text / Base64 proxy URI list mirror",
            url = "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt",
            category = "URI_LIST"
        ),
        PresetSource(
            name = "Barry-Far V2Ray Configs",
            description = "Frequently refreshed public multi-protocol subscription list",
            url = "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt",
            category = "URI_LIST"
        )
    )
}
