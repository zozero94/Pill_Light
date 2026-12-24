package zero.friends.pilllight.ads

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.libraries.ads.mobile.sdk.common.AdChoicesView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import zero.friends.pilllight.R

/**
 * Custom programmatic NativeAdView styled with PillLight's green/white design system.
 * Keeps all native assets as direct Android Views for Active View & AdMob policy compliance.
 */
internal object PillLightNativeAdViewFactory {
    private class ViewHolder(
        val iconView: ImageView,
        val textColumn: LinearLayout,
        val headlineView: TextView,
        val subtitleView: TextView,
        val ctaView: TextView,
        val adChoicesView: AdChoicesView,
        var boundNativeAd: NativeAd? = null,
    )

    fun create(context: Context): NativeAdView {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val cardBgColor = if (isDark) Color.parseColor("#18202B") else Color.WHITE
        val borderColor = if (isDark) Color.parseColor("#283342") else Color.parseColor("#E2E8E4")
        val iconBgColor = if (isDark) Color.parseColor("#133122") else Color.parseColor("#D5FCE0")
        val accentTextColor = if (isDark) Color.parseColor("#22C55E") else Color.parseColor("#006B2C")
        val badgeBgColor = if (isDark) Color.parseColor("#133122") else Color.parseColor("#DCFCE7")
        val ctaBorderColor = if (isDark) Color.parseColor("#1F4D35") else Color.parseColor("#A7F3D0")
        val headlineColor = if (isDark) Color.parseColor("#F3F6FA") else Color.parseColor("#141B2B")
        val subtitleColor = if (isDark) Color.parseColor("#A7B4C4") else Color.parseColor("#3E4A3D")

        val nativeAdView = NativeAdView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            background = GradientDrawable().apply {
                setColor(cardBgColor)
                setStroke(context.dp(1), borderColor)
                cornerRadius = context.dpFloat(16f)
            }
            clipToPadding = false
        }

        val iconView = ImageView(context).apply {
            val size = context.dp(40)
            layoutParams = LinearLayout.LayoutParams(size, size)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(iconBgColor)
                cornerRadius = context.dpFloat(10f)
            }
            clipToOutline = true
            contentDescription = null
        }

        val adBadgeView = TextView(context).apply {
            text = "AD"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accentTextColor)
            background = GradientDrawable().apply {
                setColor(badgeBgColor)
                cornerRadius = context.dpFloat(4f)
            }
            gravity = Gravity.CENTER
            minWidth = context.dp(18)
            minHeight = context.dp(16)
            setPadding(context.dp(5), context.dp(1), context.dp(5), context.dp(1))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = context.dp(6)
            }
        }

        val headlineView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(headlineColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            )
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(adBadgeView)
            addView(headlineView)
        }

        val subtitleView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(subtitleColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = context.dp(2)
            }
        }

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                marginStart = context.dp(10)
                marginEnd = context.dp(10)
            }
            addView(topRow)
            addView(subtitleView)
        }

        val adChoicesView = AdChoicesView(context).apply {
            val minSize = context.dp(16)
            minimumWidth = minSize
            minimumHeight = minSize
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = context.dp(8)
            }
        }

        val ctaView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(accentTextColor)
            background = GradientDrawable().apply {
                setColor(badgeBgColor)
                setStroke(context.dp(1), ctaBorderColor)
                cornerRadius = context.dpFloat(999f)
            }
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = context.dp(34)
            maxWidth = context.dp(116)
            setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        val rightActionColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            addView(adChoicesView)
            addView(ctaView)
        }

        val contentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(10))
            addView(iconView)
            addView(textColumn)
            addView(rightActionColumn)
        }

        nativeAdView.addView(contentRow)

        nativeAdView.setTag(
            R.id.pill_light_native_ad_view_holder,
            ViewHolder(
                iconView = iconView,
                textColumn = textColumn,
                headlineView = headlineView,
                subtitleView = subtitleView,
                ctaView = ctaView,
                adChoicesView = adChoicesView,
            ),
        )
        return nativeAdView
    }

    fun bind(nativeAdView: NativeAdView, nativeAd: NativeAd) {
        val holder = nativeAdView.getTag(R.id.pill_light_native_ad_view_holder) as? ViewHolder ?: return
        if (holder.boundNativeAd === nativeAd) return

        val context = nativeAdView.context
        val iconDrawable = nativeAd.icon?.drawable
        if (iconDrawable != null) {
            holder.iconView.setImageDrawable(iconDrawable)
            holder.iconView.visibility = View.VISIBLE
            nativeAdView.iconView = holder.iconView
            (holder.textColumn.layoutParams as? LinearLayout.LayoutParams)?.marginStart = context.dp(10)
        } else {
            holder.iconView.setImageDrawable(null)
            holder.iconView.visibility = View.GONE
            nativeAdView.iconView = null
            (holder.textColumn.layoutParams as? LinearLayout.LayoutParams)?.marginStart = 0
        }

        holder.headlineView.text = nativeAd.headline.orEmpty()
        nativeAdView.headlineView = holder.headlineView

        val bodyText = nativeAd.body?.takeIf { it.isNotBlank() }
        val advertiserText = nativeAd.advertiser?.takeIf { it.isNotBlank() }
        when {
            bodyText != null -> {
                holder.subtitleView.text = bodyText
                holder.subtitleView.visibility = View.VISIBLE
                nativeAdView.bodyView = holder.subtitleView
                nativeAdView.advertiserView = null
            }
            advertiserText != null -> {
                holder.subtitleView.text = advertiserText
                holder.subtitleView.visibility = View.VISIBLE
                nativeAdView.bodyView = null
                nativeAdView.advertiserView = holder.subtitleView
            }
            else -> {
                holder.subtitleView.text = ""
                holder.subtitleView.visibility = View.GONE
                nativeAdView.bodyView = null
                nativeAdView.advertiserView = null
            }
        }

        val ctaText = nativeAd.callToAction?.takeIf { it.isNotBlank() }
        if (ctaText != null) {
            holder.ctaView.text = ctaText
            holder.ctaView.visibility = View.VISIBLE
            nativeAdView.callToActionView = holder.ctaView
        } else {
            holder.ctaView.text = ""
            holder.ctaView.visibility = View.GONE
            nativeAdView.callToActionView = null
        }

        nativeAdView.adChoicesView = holder.adChoicesView
        nativeAdView.registerNativeAd(nativeAd, null)
        holder.boundNativeAd = nativeAd
    }

    fun release(nativeAdView: NativeAdView) {
        (nativeAdView.getTag(R.id.pill_light_native_ad_view_holder) as? ViewHolder)?.boundNativeAd = null
        nativeAdView.setTag(R.id.pill_light_native_ad_view_holder, null)
        nativeAdView.destroy()
    }

    private fun Context.dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    private fun Context.dpFloat(value: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics,
        )
}
