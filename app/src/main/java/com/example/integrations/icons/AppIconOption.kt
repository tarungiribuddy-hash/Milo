package com.example.integrations.icons

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.example.R

enum class AppIconOption(
    val id: String,
    val label: String,
    val aliasClassName: String,
    @DrawableRes val previewResId: Int
) {
    LEAF_M("leaf_m", "Leaf M", "com.example.IconLeafM", R.drawable.ic_milo_leaf_m_preview),
    SMILE_LIGHT("smile_light", "Smile Light", "com.example.IconSmileLight", R.drawable.ic_milo_smile_light_preview),
    ARROW_DARK("arrow_dark", "Arrow Dark", "com.example.IconArrowDark", R.drawable.ic_milo_arrow_dark_preview),
    WALLET_MINT("wallet_mint", "Wallet Mint", "com.example.IconWalletMint", R.drawable.ic_milo_wallet_mint_preview),
    DOT_NAVY("dot_navy", "Dot Navy", "com.example.IconDotNavy", R.drawable.ic_milo_dot_navy_preview),
    GRADIENT_M("gradient_m", "Gradient M", "com.example.IconGradientM", R.drawable.ic_milo_gradient_m_preview),
    WALLET_DARK("wallet_dark", "Wallet Dark", "com.example.IconWalletDark", R.drawable.ic_milo_wallet_dark_preview),
    LEAF_LIGHT("leaf_light", "Leaf Light", "com.example.IconLeafLight", R.drawable.ic_milo_leaf_light_preview),
    CHART_GREEN("chart_green", "Chart Green", "com.example.IconChartGreen", R.drawable.ic_milo_chart_green_preview),
    SMILE_DARK("smile_dark", "Smile Dark", "com.example.IconSmileDark", R.drawable.ic_milo_smile_dark_preview),
    ARROW_MINT("arrow_mint", "Arrow Mint", "com.example.IconArrowMint", R.drawable.ic_milo_arrow_mint_preview),
    RIBBON_BLUE("ribbon_blue", "Ribbon Blue", "com.example.IconRibbonBlue", R.drawable.ic_milo_ribbon_blue_preview),
    WALLET_CREAM("wallet_cream", "Wallet Cream", "com.example.IconWalletCream", R.drawable.ic_milo_wallet_cream_preview),
    WAVE_DOT("wave_dot", "Wave Dot", "com.example.IconWaveDot", R.drawable.ic_milo_wave_dot_preview),
    SWOOSH_M("swoosh_m", "Swoosh M", "com.example.IconSwooshM", R.drawable.ic_milo_swoosh_m_preview),
    SPROUT_CREAM("sprout_cream", "Sprout Cream", "com.example.IconSproutCream", R.drawable.ic_milo_sprout_cream_preview);

    companion object {
        val DEFAULT: AppIconOption = LEAF_M

        fun fromId(id: String?): AppIconOption =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

object AppIconManager {

    /**
     * Switches the active launcher activity-alias.
     * Enables the target alias FIRST before disabling the others so the app never disappears
     * from the launcher mid-transition.
     */
    fun applyIcon(context: Context, target: AppIconOption) {
        val pm = context.packageManager
        val pkg = context.packageName
        val targetComponent = ComponentName(pkg, target.aliasClassName)

        if (pm.getComponentEnabledSetting(targetComponent) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }

        for (option in AppIconOption.entries) {
            if (option == target) continue
            val comp = ComponentName(pkg, option.aliasClassName)
            val state = pm.getComponentEnabledSetting(comp)
            if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    comp,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    fun currentActiveIcon(context: Context): AppIconOption {
        val pm = context.packageManager
        val pkg = context.packageName
        for (option in AppIconOption.entries) {
            val comp = ComponentName(pkg, option.aliasClassName)
            val state = pm.getComponentEnabledSetting(comp)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return option
            }
        }
        return AppIconOption.DEFAULT
    }
}
