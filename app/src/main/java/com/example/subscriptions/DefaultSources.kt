package com.example.subscriptions

/**
 * Public Clash/Mihomo and URI subscription sources. These are mutable community feeds,
 * not individually operated VPN servers or a guarantee of availability or safety.
 */
object DefaultSources {
    data class PresetSource(val name: String, val description: String, val url: String, val category: String)

    val presets: List<PresetSource> = listOf(
        PresetSource("NodesRadar Verified Clash", "500 recommended nodes; independently tested every 6 hours from Germany and Singapore. Results vary by user network.", "https://radarhub.top/clash.yaml", "CLASH_YAML"),
        PresetSource("NodesRadar Leon406 Verified URI", "Base64 V2Ray feed; 1,812 of 1,833 tested nodes passed in its Dec 27 report. Results vary by user network.", "https://radarhub.top/by-source/leon406-subcrawler.txt", "BASE64_URI_LIST"),
        PresetSource("Zhuhaiuk Free Nodes", "Clash YAML community feed", "https://raw.githubusercontent.com/zhuhaiuk/free-nodes/main/clash_config.yaml", "CLASH_YAML"),
        PresetSource("Lemonnova Clash Nodes", "Clash YAML community feed", "https://raw.githubusercontent.com/lemonnova/free-clash-nodes/main/clash.yaml", "CLASH_YAML"),
        PresetSource("Passionsu Free Nodes", "Multi-region Clash YAML feed", "https://raw.githubusercontent.com/passionsu-su/free-nodes/main/clash/cn.yaml", "CLASH_YAML"),
        PresetSource("Au1rxx Verified Clash", "Current public Clash feed; migrated from the obsolete screenshot path", "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/clash.yaml", "CLASH_YAML"),
        PresetSource("Komeiji6 CMFA Merged", "Merged Clash Meta / CMFA configuration", "https://raw.githubusercontent.com/Komeiji6/Clash-config/main/cmfa-merged-config.yaml", "CLASH_YAML"),
        PresetSource("Peasoft NoMoreWalls Meta", "Clash Meta / Mihomo aggregator", "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.meta.yml", "CLASH_YAML"),
        PresetSource("Mahdibland V2RayAggregator", "Merged YAML aggregator feed", "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge_yaml.yml", "CLASH_YAML"),
        PresetSource("Mahdibland Eternity", "Public Shadowsocks / proxy YAML pool", "https://raw.githubusercontent.com/mahdibland/ShadowsocksAggregator/master/Eternity.yml", "CLASH_YAML"),
        PresetSource("Snakem982 ProxyPool Meta", "Automated Clash Meta proxy pool", "https://raw.githubusercontent.com/snakem982/proxypool/main/source/clash-meta-2.yaml", "CLASH_YAML"),
        PresetSource("Ermaozi Get Subscribe", "Public Clash YAML mirror", "https://raw.githubusercontent.com/ermaozi/get_subscribe/main/subscribe/clash.yml", "CLASH_YAML"),
        PresetSource("Peasoft NoMoreWalls TXT", "Plain-text / Base64 proxy URI feed", "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list.txt", "URI_LIST"),
        PresetSource("Barry-Far V2Ray Configs", "Public multi-protocol subscription list", "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt", "URI_LIST"),
        PresetSource("Jifeng250 Free Nodes", "Auto-refreshed Clash/Mihomo feed", "https://raw.githubusercontent.com/jifeng250/free-nodes/main/clash.yaml", "CLASH_YAML"),
        PresetSource("Guo0914 Free Node", "Community Clash subscription", "https://raw.githubusercontent.com/guo0914/Free-Node/main/clash.yaml", "CLASH_YAML"),
        PresetSource("Haiwanai Daily Nodes", "Daily checked public Clash feed", "https://raw.githubusercontent.com/haiwanai/free-nodes/main/sub.yaml", "CLASH_YAML"),
        PresetSource("735754647 Free Nodes", "Public Clash feed and connectivity benchmark", "https://735754647.github.io/Free-Nodes/clash.yaml", "CLASH_YAML"),
        PresetSource("Wzmwayne Sanitized Nodes", "Sanitized Clash YAML feed", "https://raw.githubusercontent.com/wzmwayne/proxy-node/main/output/yoyapai/clash.yaml", "CLASH_YAML"),
        PresetSource("NETRA Select • Clash", "منتخب‌های پالایش‌شده نترا؛ پالایش اولیه از منابع ثالث و انتخاب نهایی روی شبکه همین دستگاه.", "https://studiostraightway-cmd.github.io/NETRA-V/feeds/netra-select.yaml", "CLASH_YAML"),
        PresetSource("NETRA Select • URI", "فهرست URI منتخب نترا؛ گره‌ها عمومی و متعلق به اپراتورهای ثالث هستند.", "https://studiostraightway-cmd.github.io/NETRA-V/feeds/netra-select.txt", "URI_LIST")
    )
}
