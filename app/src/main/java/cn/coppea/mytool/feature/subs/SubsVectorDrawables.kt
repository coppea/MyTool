package cn.coppea.mytool.feature.subs

import cn.coppea.mytool.R

internal data class SubsVectorSpec(
    val resId: Int,
    val opticalScale: Float,
)

/**
 * Static registry mapping subscription icon keys to Android VectorDrawable resources
 * under `res/drawable/ic_subs_*.xml` so R8 / Resource Shrinker retain every asset.
 */
internal object SubsVectorDrawables {
    private const val SCALE_LAWNICONS = 1.23f
    private const val SCALE_ARCTICONS = 1.15f
    private const val SCALE_LOBE = 1.04f
    private const val SCALE_LUCIDE = 1.00f

    val KEYS: Set<String> = linkedSetOf(
        // Upgraded category icons
        "vps",
        "domain",
        "insurance",
        "sim",
        // 影音娱乐
        "youku",
        "tencentvideo",
        "iqiyi",
        "bilibili",
        "youtube",
        "netflix",
        "netease",
        "qqmusic",
        "kugou",
        "spotify",
        "applemusic",
        // 电商社交
        "taobao",
        "jd",
        "meituan",
        "wechat",
        "alipay",
        "qq",
        "douyin",
        "xiaohongshu",
        "zhihu",
        "weread",
        // 网盘效率
        "xunlei",
        "baidu",
        "aliyundrive",
        "quark",
        "pan115",
        "pikpak",
        "onedrive",
        "icloud",
        "wps",
        "onepassword",
        // AI 与云服务
        "chatgpt",
        "claude",
        "gemini",
        "deepseek",
        "tencentcloud",
        "aliyun",
        "cloudflare",
        "aws",
        "oracle",
        "gcp",
        "azure",
        "digitalocean",
        "proxmox",
        "github",
        "telegram",
        "steam",
        "duolingo",
    )

    fun forKey(key: String): SubsVectorSpec? = when (key) {
        // Upgraded category icons
        "vps" -> SubsVectorSpec(R.drawable.ic_subs_vps, SCALE_LAWNICONS)
        "domain" -> SubsVectorSpec(R.drawable.ic_subs_domain, SCALE_LUCIDE)
        "insurance" -> SubsVectorSpec(R.drawable.ic_subs_insurance, SCALE_LUCIDE)
        "sim" -> SubsVectorSpec(R.drawable.ic_subs_sim, SCALE_LUCIDE)
        // 影音娱乐
        "youku" -> SubsVectorSpec(R.drawable.ic_subs_youku, SCALE_LAWNICONS)
        "tencentvideo" -> SubsVectorSpec(R.drawable.ic_subs_tencentvideo, SCALE_LAWNICONS)
        "iqiyi" -> SubsVectorSpec(R.drawable.ic_subs_iqiyi, SCALE_LAWNICONS)
        "bilibili" -> SubsVectorSpec(R.drawable.ic_subs_bilibili, SCALE_LAWNICONS)
        "youtube" -> SubsVectorSpec(R.drawable.ic_subs_youtube, SCALE_LAWNICONS)
        "netflix" -> SubsVectorSpec(R.drawable.ic_subs_netflix, SCALE_LAWNICONS)
        "netease" -> SubsVectorSpec(R.drawable.ic_subs_netease, SCALE_LAWNICONS)
        "qqmusic" -> SubsVectorSpec(R.drawable.ic_subs_qqmusic, SCALE_LAWNICONS)
        "kugou" -> SubsVectorSpec(R.drawable.ic_subs_kugou, SCALE_LAWNICONS)
        "spotify" -> SubsVectorSpec(R.drawable.ic_subs_spotify, SCALE_LAWNICONS)
        "applemusic" -> SubsVectorSpec(R.drawable.ic_subs_applemusic, SCALE_LAWNICONS)
        // 电商社交
        "taobao" -> SubsVectorSpec(R.drawable.ic_subs_taobao, SCALE_LAWNICONS)
        "jd" -> SubsVectorSpec(R.drawable.ic_subs_jd, SCALE_LAWNICONS)
        "meituan" -> SubsVectorSpec(R.drawable.ic_subs_meituan, SCALE_ARCTICONS)
        "wechat" -> SubsVectorSpec(R.drawable.ic_subs_wechat, SCALE_LAWNICONS)
        "alipay" -> SubsVectorSpec(R.drawable.ic_subs_alipay, SCALE_LAWNICONS)
        "qq" -> SubsVectorSpec(R.drawable.ic_subs_qq, SCALE_LAWNICONS)
        "douyin" -> SubsVectorSpec(R.drawable.ic_subs_douyin, SCALE_LAWNICONS)
        "xiaohongshu" -> SubsVectorSpec(R.drawable.ic_subs_xiaohongshu, SCALE_LAWNICONS)
        "zhihu" -> SubsVectorSpec(R.drawable.ic_subs_zhihu, SCALE_LAWNICONS)
        "weread" -> SubsVectorSpec(R.drawable.ic_subs_weread, SCALE_LAWNICONS)
        // 网盘效率
        "xunlei" -> SubsVectorSpec(R.drawable.ic_subs_xunlei, SCALE_ARCTICONS)
        "baidu" -> SubsVectorSpec(R.drawable.ic_subs_baidu, SCALE_LAWNICONS)
        "aliyundrive" -> SubsVectorSpec(R.drawable.ic_subs_aliyundrive, SCALE_LAWNICONS)
        "quark" -> SubsVectorSpec(R.drawable.ic_subs_quark, SCALE_LAWNICONS)
        "pan115" -> SubsVectorSpec(R.drawable.ic_subs_pan115, SCALE_LAWNICONS)
        "pikpak" -> SubsVectorSpec(R.drawable.ic_subs_pikpak, SCALE_LAWNICONS)
        "onedrive" -> SubsVectorSpec(R.drawable.ic_subs_onedrive, SCALE_LAWNICONS)
        "icloud" -> SubsVectorSpec(R.drawable.ic_subs_icloud, SCALE_ARCTICONS)
        "wps" -> SubsVectorSpec(R.drawable.ic_subs_wps, SCALE_LAWNICONS)
        "onepassword" -> SubsVectorSpec(R.drawable.ic_subs_onepassword, SCALE_LAWNICONS)
        // AI 与云服务
        "chatgpt" -> SubsVectorSpec(R.drawable.ic_subs_chatgpt, SCALE_LAWNICONS)
        "claude" -> SubsVectorSpec(R.drawable.ic_subs_claude, SCALE_LAWNICONS)
        "gemini" -> SubsVectorSpec(R.drawable.ic_subs_gemini, SCALE_LAWNICONS)
        "deepseek" -> SubsVectorSpec(R.drawable.ic_subs_deepseek, SCALE_LAWNICONS)
        "tencentcloud" -> SubsVectorSpec(R.drawable.ic_subs_tencentcloud, SCALE_LOBE)
        "aliyun" -> SubsVectorSpec(R.drawable.ic_subs_aliyun, SCALE_LOBE)
        "cloudflare" -> SubsVectorSpec(R.drawable.ic_subs_cloudflare, SCALE_ARCTICONS)
        "aws" -> SubsVectorSpec(R.drawable.ic_subs_aws, SCALE_ARCTICONS)
        "oracle" -> SubsVectorSpec(R.drawable.ic_subs_oracle, SCALE_LAWNICONS)
        "gcp" -> SubsVectorSpec(R.drawable.ic_subs_gcp, SCALE_LAWNICONS)
        "azure" -> SubsVectorSpec(R.drawable.ic_subs_azure, SCALE_LAWNICONS)
        "digitalocean" -> SubsVectorSpec(R.drawable.ic_subs_digitalocean, SCALE_ARCTICONS)
        "proxmox" -> SubsVectorSpec(R.drawable.ic_subs_proxmox, SCALE_LAWNICONS)
        "github" -> SubsVectorSpec(R.drawable.ic_subs_github, SCALE_LAWNICONS)
        "telegram" -> SubsVectorSpec(R.drawable.ic_subs_telegram, SCALE_LAWNICONS)
        "steam" -> SubsVectorSpec(R.drawable.ic_subs_steam, SCALE_LAWNICONS)
        "duolingo" -> SubsVectorSpec(R.drawable.ic_subs_duolingo, SCALE_LAWNICONS)
        else -> null
    }
}
