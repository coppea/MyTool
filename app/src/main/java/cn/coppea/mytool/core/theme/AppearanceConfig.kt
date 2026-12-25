package cn.coppea.mytool.core.theme

enum class ThemePreset(val label: String) {
    Default("默认"),
    Ios("iOS"),
    Nothing("Nothing"),
}

enum class DarkPreference(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

data class AppearanceConfig(
    val preset: ThemePreset = ThemePreset.Default,
    val dark: DarkPreference = DarkPreference.System,
    val pureBlackDark: Boolean = false,
    val dynamicColor: Boolean = true,
    val glass: Boolean = false,
)
