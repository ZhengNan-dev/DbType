package com.zhengnan.dbtype.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.zhengnan.dbtype.graphics.DbColorOsMaterial
import com.zhengnan.dbtype.graphics.DbLogoDrawable
import com.zhengnan.dbtype.graphics.SfSymbols
import com.zhengnan.dbtype.settings.BRAND_COLOR_ID
import com.zhengnan.dbtype.settings.CANDIDATE_COLOR_ID
import com.zhengnan.dbtype.settings.DbTypeSettings
import com.zhengnan.dbtype.settings.FONT_MODE_DOUBAO
import com.zhengnan.dbtype.settings.FONT_MODE_SF_PRO
import com.zhengnan.dbtype.settings.FONT_MODE_SYSTEM
import com.zhengnan.dbtype.xposed.HookEnvironment
import com.zhengnan.dbtype.xposed.Log
import com.zhengnan.dbtype.xposed.hookAfter
import com.zhengnan.dbtype.xposed.hookBefore
import com.zhengnan.dbtype.xposed.loadClassOrNull
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object DbResourceHooks {
    private const val DOUBAO_PACKAGE = "com.bytedance.android.doubaoime"
    private const val MODULE_PACKAGE = "com.zhengnan.dbtype"
    private const val MODULE_ACTIVITY = "com.zhengnan.dbtype.MainActivity"

    private const val CANDIDATE_ITEM_VIEW = "com.bytedance.common_biz.tool_bar.view.widgets.CandidateItemView"
    private const val CANDIDATE_LIST_VIEW = "com.bytedance.common_biz.tool_bar.view.views.CandidateListView"
    private const val CANDIDATE_IDLE_VIEW = "com.bytedance.common_biz.tool_bar.view.views.CandidateIdleView"
    private const val UPGRADE_TIPS_UI = "com.bytedance.android.input.keyboard.AppUpgradeTipsUI"
    private const val ABOUT_FRAGMENT = "com.bytedance.android.input.fragment.settings.AboutFragment"
    private const val TOOLBOX_KEYBOARD_VIEW = "com.bytedance.common_biz.tool_box.ToolboxKeyboardView"
    private const val TOOLBAR_CLIPBOARD_VIEW = "com.bytedance.android.input.keyboard.toolbar.clipboard.ToolbarClipboardLayoutImpl"
    private const val TAG_TOOLBOX_DEBUG_ENTRY = "dbtype_toolbox_debug_entry"

    private val resourcePackageCache = Collections.synchronizedMap(WeakHashMap<Resources, MutableMap<Int, Boolean>>())
    private val toolbarContours = WeakHashMap<View, ToolbarContour>()
    private val idleViews = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val toolboxViews = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val clipboardBarViews = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val hiddenIdleViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val longClickBoundLogos = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val originalLogoDrawables = WeakHashMap<ImageView, Drawable?>()
    private val originalLogoPaddings = WeakHashMap<ImageView, Rect>()
    private val candidateListViews = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    @Volatile private var moduleAssetsProvider: (() -> AssetManager)? = null

    @Volatile private var btnLogoId: Int = 0
    @Volatile private var pinyinContainerId: Int = 0
    @Volatile private var pinyinScrollId: Int = 0
    @Volatile private var candidateScrollId: Int = 0
    @Volatile private var toolboxHeaderId: Int = 0
    @Volatile private var bgToolbarBtnId: Int = 0
    @Volatile private var bgToolbarBtnTransId: Int = 0
    @Volatile private var bgCandHighlightId: Int = 0
    @Volatile private var bgCandPressedId: Int = 0
    @Volatile private var bgCandPinId: Int = 0

    private val staticColorNames = mapOf(
        "navigation_bar_normal" to Color.TRANSPARENT,
        "keyboard_top_border" to Color.TRANSPARENT
    )
    private val candidateColorNames = setOf(
        "candidate_item_text_highlighted",
        "candidate_pinyin_segment_text_highlighted"
    )
    private val brandHueShiftColorNames = setOf(
        "theme_color",
        "ime_color_primary",
        "ime_color_4f84ff",
        "ime_key_blue_clickable_bg_color",
        "common_button_bk",
        "emoji_btn_send_enable_bg",
        "custom_toolbar_selected_text",
        "ime_animated_status_icon",
        "ime_alert_dialog_primary_button_bg",
        "cross_device_clipboard_button_primary",
        "ime_button_bg_style_2",
        "account_dialog_primary_btn_bg",
        "common_mid_text",
        "common_phrase_spannable",
        "dialect_region_chip_text",
        "idle_tip_action_text",
        "ime_color_view_checkbox_text_focus_color",
        "ime_input_mode_text_more",
        "ime_keyboard_candidate_font_bg",
        "ime_keyboard_candidate_text_color",
        "ime_title_right_text",
        "ime_word_segmentation_item_selected_bg_color",
        "oui_b_blue_bg",
        "oui_b_blue_fg",
        "oui_b_blue_fg_light",
        "oui_blue_bg_high_contrast",
        "oui_blue_fg",
        "oui_blue_fg_weak",
        "oui_brand_b_blue_5",
        "oui_brand_b_blue_6",
        "oui_brand_b_blue_7",
        "oui_dark_brand_b_blue_5",
        "oui_dark_brand_b_blue_6",
        "oui_dark_brand_b_blue_7",
        "oui_light_brand_b_blue_5",
        "oui_light_brand_b_blue_6",
        "oui_light_brand_b_blue_7",
        "oui_light_advanced_fill_highlighted",
        "oui_text_highlight_color",
        "super_transfer_primary_button_bg",
        "super_transfer_sheet_link",
        "sms_permission_primary_bg",
        "desktop_copy_button_bg",
        "dialect_region_chip_bg",
        "offline_voice_recommend_bg",
        "offline_voice_replace_bg"
    )

    private val resolvedStaticColors = HashMap<Int, Int>()
    private val resolvedCandidateColors = HashSet<Int>()
    private val resolvedBrandColors = HashSet<Int>()

    fun hookAll(resources: Resources, getModuleAssets: () -> AssetManager) {
        moduleAssetsProvider = getModuleAssets
        resolveHostResourceIds(resources)
        hookColorResources()
        hookCandidateViews(getModuleAssets)
        hookToolbarAndLogo()
        hookToolbarClipboardView()
        hookToolboxQuickEntry()
        hookDisableUpgradeTips()
        hookAboutFragmentEntry()
        DbTypeSettings.addChangeListener {
            mainHandler.post {
                val views = synchronized(idleViews) { idleViews.toList() }
                views.forEach { reconcileToolbarButtons(it) }
                val candViews = synchronized(candidateListViews) { candidateListViews.toList() }
                candViews.forEach { applyCandidateMargins(it) }
                val clipViews = synchronized(clipboardBarViews) { clipboardBarViews.toList() }
                clipViews.forEach { styleToolbarClipboardBar(it) }
                refreshToolboxEntryViews()
            }
        }
    }

    /** 供豆包 `:Setting` 子进程单独安装设置页关于入口，不触碰 IME 渲染与剪贴板。 */
    fun hookAboutFragmentEntryOnly() {
        hookAboutFragmentEntry()
    }

    private fun resolveHostResourceIds(res: Resources) {
        fun id(name: String, type: String): Int =
            runCatching { res.getIdentifier(name, type, DOUBAO_PACKAGE) }.getOrDefault(0)

        btnLogoId = id("btn_logo", "id")
        pinyinContainerId = id("candidate_pinyin_container", "id")
        pinyinScrollId = id("candidate_pinyin_scroll", "id")
        candidateScrollId = id("candidate_scroll", "id")
        toolboxHeaderId = id("toolbox_header_container", "id")
        bgToolbarBtnId = id("bg_toolbar_btn", "drawable")
        bgToolbarBtnTransId = id("bg_toolbar_btn_transparent", "drawable")
        bgCandHighlightId = id("bg_candidate_item_highlighted", "drawable")
        bgCandPressedId = id("bg_candidate_item_pressed", "drawable")
        bgCandPinId = id("bg_candidate_item_pin_selected", "drawable")

        staticColorNames.forEach { (name, replacement) ->
            val resId = id(name, "color")
            if (resId != 0) resolvedStaticColors[resId] = replacement
        }
        candidateColorNames.forEach { name ->
            val resId = id(name, "color")
            if (resId != 0) resolvedCandidateColors += resId
        }
        brandHueShiftColorNames.forEach { name ->
            val resId = id(name, "color")
            if (resId != 0) resolvedBrandColors += resId
        }
        Log.i(
            "Resolved host IDs: logo=$btnLogoId, pinyin=$pinyinContainerId, " +
                "candColors=${resolvedCandidateColors.size}, brandColors=${resolvedBrandColors.size}"
        )
    }

    private fun hookColorResources() {
        runCatching {
            Resources::class.java.getMethod("getColor", Int::class.javaPrimitiveType).hookAfter { param ->
                val res = param.thisObject as? Resources ?: return@hookAfter
                val resId = param[0] as? Int ?: return@hookAfter
                if (!isDoubaoResource(res, resId)) return@hookAfter
                replaceColorIfMatched(resId, param.result as Int, res)?.let { param.result = it }
            }
            Resources::class.java.getMethod("getColor", Int::class.javaPrimitiveType, Resources.Theme::class.java)
                .hookAfter { param ->
                    val res = param.thisObject as? Resources ?: return@hookAfter
                    val resId = param[0] as? Int ?: return@hookAfter
                    if (!isDoubaoResource(res, resId)) return@hookAfter
                    replaceColorIfMatched(resId, param.result as Int, res)?.let { param.result = it }
                }
            Resources::class.java.getMethod("getColorStateList", Int::class.javaPrimitiveType, Resources.Theme::class.java)
                .hookAfter { param ->
                    val res = param.thisObject as? Resources ?: return@hookAfter
                    val resId = param[0] as? Int ?: return@hookAfter
                    if (!isDoubaoResource(res, resId)) return@hookAfter
                    val list = param.result as? ColorStateList ?: return@hookAfter
                    replaceColorIfMatched(resId, list.defaultColor, res)?.let {
                        param.result = ColorStateList.valueOf(it)
                    }
                }
            Log.i("Success: Hook Doubao color resources")
        }.onFailure {
            Log.e("Failed: Hook Doubao color resources")
            Log.e(it)
        }
    }

    private fun replaceColorIfMatched(resId: Int, origColor: Int, res: Resources): Int? {
        resolvedStaticColors[resId]?.let { return it }
        val settings = DbTypeSettings.readSnapshotXposed(res)
        if (resId in resolvedCandidateColors) {
            return settings.appearanceColors.getValue(CANDIDATE_COLOR_ID)
        }
        if (resId in resolvedBrandColors) {
            return shiftBrandColor(origColor, settings.appearanceColors.getValue(BRAND_COLOR_ID))
        }
        return null
    }

    private fun shiftBrandColor(sourceColor: Int, userBrand: Int): Int {
        if (DbKeyboardDrawClassifier.isBrandBlueColor(sourceColor)) {
            return (sourceColor and 0xFF000000.toInt()) or (userBrand and 0x00FFFFFF)
        }
        val defaultHsv = FloatArray(3)
        val userHsv = FloatArray(3)
        val srcHsv = FloatArray(3)
        Color.colorToHSV(0xFF4F84FF.toInt(), defaultHsv)
        Color.colorToHSV(userBrand, userHsv)
        Color.colorToHSV(sourceColor, srcHsv)
        srcHsv[0] = userHsv[0]
        srcHsv[1] = (srcHsv[1] + (userHsv[1] - defaultHsv[1])).coerceIn(0f, 1f)
        srcHsv[2] = (srcHsv[2] + (userHsv[2] - defaultHsv[2])).coerceIn(0f, 1f)
        return Color.HSVToColor(Color.alpha(sourceColor), srcHsv)
    }

    private fun openDbTypeSettings(context: Context) {
        DbEmbeddedSettingsHost.openSettings(context)
    }

    private fun hookCandidateViews(getModuleAssets: () -> AssetManager) {
        runCatching {
            val itemClass = loadClassOrNull(CANDIDATE_ITEM_VIEW) ?: return
            // CandidateItemView.b(int state) 负责绑定普通/高亮/置顶颜色和背景
            itemClass.getDeclaredMethod("b", Int::class.javaPrimitiveType).hookAfter { param ->
                val view = param.thisObject as? TextView ?: return@hookAfter
                val state = param[0] as Int
                val settings = DbTypeSettings.readSnapshotXposed(view.resources)
                if (state == 1) {
                    view.setTextColor(settings.appearanceColors.getValue(CANDIDATE_COLOR_ID))
                    view.background?.let { bg ->
                        bg.alpha = settings.candidateBgAlpha
                        applyCornerIfGradient(bg, settings.candidateBgCorner * view.resources.displayMetrics.density)
                    }
                }
                when (settings.fontMode) {
                    FONT_MODE_SF_PRO -> {
                        val assets = runCatching(getModuleAssets).getOrNull()
                        if (assets != null) {
                            val weight = if (state == 1) 550 else 400
                            SfSymbols.getTypeface(assets, weight = weight, hostResources = view.resources)?.let {
                                view.typeface = it
                            }
                        }
                    }
                    FONT_MODE_SYSTEM -> {
                        val weight = if (state == 1) 550 else 400
                        view.typeface = runCatching {
                            Typeface.create(Typeface.DEFAULT, weight, false)
                        }.getOrDefault(Typeface.DEFAULT)
                    }
                    FONT_MODE_DOUBAO -> Unit
                }
            }

            // 候选栏与拼音滚动条：追踪 CandidateListView 实例并覆盖 m() / l(String, String) 排版后的边距
            val listClass = loadClassOrNull(CANDIDATE_LIST_VIEW)
            listClass?.declaredMethods?.filter { method ->
                method.name == "onAttachedToWindow" ||
                    (method.name == "m" && method.parameterCount == 0) ||
                    (method.name == "l" && method.parameterCount == 2 &&
                        method.parameterTypes[0] == String::class.java &&
                        method.parameterTypes[1] == String::class.java)
            }?.forEach { method ->
                method.hookAfter { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookAfter
                    synchronized(candidateListViews) { candidateListViews.add(root) }
                    applyCandidateMargins(root)
                    DbPinyinEditHooks.attachToCandidateListView(root)
                }
            }
            Log.i("Success: Hook Doubao candidate views")
        }.onFailure {
            Log.e("Failed: Hook Doubao candidate views")
            Log.e(it)
        }
    }

    private fun applyCandidateMargins(root: ViewGroup) {
        val settings = DbTypeSettings.readSnapshotXposed(root.resources)
        val dm = root.resources.displayMetrics
        val density = dm.density
        val targetPinyinStart = (settings.candidatePinyinMarginDp * density).roundToInt()

        val pScrollId = pinyinScrollId.takeIf { it != 0 }
            ?: runCatching { root.resources.getIdentifier("candidate_pinyin_scroll", "id", DOUBAO_PACKAGE) }.getOrDefault(0)
                .also { pinyinScrollId = it }
        if (pScrollId != 0) {
            root.findViewById<View>(pScrollId)?.let { scroll ->
                val lp = scroll.layoutParams
                if (lp is ViewGroup.MarginLayoutParams) {
                    var changed = false
                    if (lp.marginStart != targetPinyinStart) {
                        lp.marginStart = targetPinyinStart
                        changed = true
                    }
                    if (lp.leftMargin != targetPinyinStart) {
                        lp.leftMargin = targetPinyinStart
                        changed = true
                    }
                    if (lp.width > 0) {
                        val minWidth = (dm.widthPixels - targetPinyinStart - (36f * density).roundToInt())
                            .coerceAtLeast(dm.widthPixels / 2)
                        if (lp.width < minWidth) {
                            lp.width = minWidth
                            changed = true
                        }
                    }
                    if (changed) {
                        scroll.layoutParams = lp
                    }
                }
            }
        }
        val pContainerId = pinyinContainerId.takeIf { it != 0 }
            ?: runCatching { root.resources.getIdentifier("candidate_pinyin_container", "id", DOUBAO_PACKAGE) }.getOrDefault(0)
                .also { pinyinContainerId = it }
        if (pContainerId != 0) {
            root.findViewById<View>(pContainerId)?.let { container ->
                // 避免与 candidate_pinyin_scroll 的 marginStart 叠加产生双倍缩进
                if (container.paddingStart != 0) {
                    container.setPaddingRelative(0, container.paddingTop, container.paddingEnd, container.paddingBottom)
                }
            }
        }

        val cScrollId = candidateScrollId.takeIf { it != 0 }
            ?: runCatching { root.resources.getIdentifier("candidate_scroll", "id", DOUBAO_PACKAGE) }.getOrDefault(0)
                .also { candidateScrollId = it }
        val recycler = (if (cScrollId != 0) root.findViewById<View>(cScrollId) else null) ?: root
        val startPx = (settings.candidateLeftMarginDp * density).roundToInt()
        if (recycler is ViewGroup && recycler.clipToPadding) {
            recycler.clipToPadding = false
        }
        if (recycler.paddingStart != startPx) {
            recycler.setPaddingRelative(startPx, recycler.paddingTop, recycler.paddingEnd, recycler.paddingBottom)
        }
        // 拼音滚动容器不裁剪内边距，防止不同字体下字母上下沿被切
        if (pScrollId != 0) {
            (root.findViewById<View>(pScrollId) as? ViewGroup)?.let { scroll ->
                if (scroll.clipToPadding) scroll.clipToPadding = false
            }
        }
        // 同步候选栏拼音文本排版与字体（仅系统字体模式替换，避免 SF Pro 较大行高裁切窄拼音条）
        val pinyinHighlightId = root.resources.getIdentifier("candidate_pinyin_highlight_text", "id", DOUBAO_PACKAGE)
        val pinyinNormalId = root.resources.getIdentifier("candidate_pinyin_normal_text", "id", DOUBAO_PACKAGE)
        val systemTf = if (settings.fontMode == FONT_MODE_SYSTEM) {
            runCatching { Typeface.create(Typeface.DEFAULT, 400, false) }.getOrDefault(Typeface.DEFAULT)
        } else null
        listOf(pinyinHighlightId, pinyinNormalId).forEach { id ->
            if (id != 0) {
                root.findViewById<TextView>(id)?.let { tv ->
                    tv.includeFontPadding = false
                    tv.gravity = Gravity.CENTER_VERTICAL
                    if (systemTf != null) {
                        tv.typeface = systemTf
                    }
                }
            }
        }
    }

    private fun applyCornerIfGradient(drawable: Drawable, radiusPx: Float) {
        val gd = drawable as? GradientDrawable ?: return
        gd.cornerRadius = radiusPx
    }

    private fun hookToolbarAndLogo() {
        runCatching {
            if (btnLogoId != 0) {
                ImageView::class.java.getMethod("setImageResource", Int::class.javaPrimitiveType)
                    .hookBefore { param ->
                        val iv = param.thisObject as? ImageView ?: return@hookBefore
                        if (iv.id != btnLogoId) return@hookBefore
                        if (!DbTypeSettings.readSnapshotXposed(iv.resources).customLogoEnabled) return@hookBefore
                        originalLogoDrawables.remove(iv)
                        iv.setImageDrawable(DbLogoDrawable(moduleAssetsProvider))
                        param.result = null
                    }
                ImageView::class.java.getMethod("setImageDrawable", Drawable::class.java)
                    .hookBefore { param ->
                        val iv = param.thisObject as? ImageView ?: return@hookBefore
                        if (iv.id != btnLogoId) return@hookBefore
                        val incoming = param[0] as? Drawable
                        if (incoming is DbLogoDrawable) return@hookBefore
                        if (incoming != null) originalLogoDrawables[iv] = incoming
                        if (!DbTypeSettings.readSnapshotXposed(iv.resources).customLogoEnabled) return@hookBefore
                        param[0] = DbLogoDrawable(moduleAssetsProvider)
                    }
            }

            // 工具栏按钮背景透明度 & ColorOS 流光轮廓
            val idleClass = loadClassOrNull(CANDIDATE_IDLE_VIEW)
            idleClass?.declaredMethods?.filter {
                it.name == "onFinishInflate" || it.name == "onAttachedToWindow" || it.name == "onWindowVisibilityChanged"
            }?.forEach { m ->
                m.hookAfter { param ->
                    val view = param.thisObject as? ViewGroup ?: return@hookAfter
                    synchronized(idleViews) { idleViews.add(view) }
                    reconcileToolbarButtons(view)
                }
            }

            View::class.java.getMethod("setBackgroundResource", Int::class.javaPrimitiveType)
                .hookAfter { param ->
                    val view = param.thisObject as? View ?: return@hookAfter
                    val resId = param[0] as? Int ?: return@hookAfter
                    if (resId != 0 && (resId == bgToolbarBtnId || resId == bgToolbarBtnTransId)) {
                        applyToolbarButtonOpacityAndContour(view)
                    }
                }
            View::class.java.getMethod("setBackground", Drawable::class.java)
                .hookBefore { param ->
                    val view = param.thisObject as? View ?: return@hookBefore
                    val parentName = (view.parent as? View)?.javaClass?.name.orEmpty()
                    if (parentName.contains("CandidateIdleView") || parentName.contains("CandidateToolbar")) {
                        val d = param[0] as? Drawable ?: return@hookBefore
                        d.alpha = DbTypeSettings.readSnapshotXposed(view.resources).toolbarIconBgOpacity
                    }
                }
            Log.i("Success: Hook Doubao toolbar & custom logo")
        }.onFailure {
            Log.e("Failed: Hook Doubao toolbar & logo")
            Log.e(it)
        }
    }

    private fun reconcileToolbarButtons(group: ViewGroup) {
        val snapshot = DbTypeSettings.readSnapshotXposed(group.resources)
        val customLogo = snapshot.customLogoEnabled
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.id == btnLogoId) {
                (child as? ImageView)?.let { iv ->
                    if (iv !in longClickBoundLogos) {
                        longClickBoundLogos.add(iv)
                        iv.isLongClickable = true
                        iv.setOnLongClickListener { v ->
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            openDbTypeSettings(v.context)
                            true
                        }
                    }
                    if (iv.background != null) applyToolbarButtonOpacityAndContour(iv)
                    if (customLogo) {
                        if (!originalLogoPaddings.containsKey(iv)) {
                            originalLogoPaddings[iv] = Rect(iv.paddingLeft, iv.paddingTop, iv.paddingRight, iv.paddingBottom)
                        }
                        val minPad = (1.5f * iv.resources.displayMetrics.density).roundToInt()
                        if (iv.paddingLeft != minPad || iv.paddingTop != minPad) {
                            iv.setPadding(minPad, minPad, minPad, minPad)
                        }
                        iv.scaleType = ImageView.ScaleType.FIT_CENTER
                        val current = iv.drawable
                        if (current !is DbLogoDrawable) {
                            if (current != null && !originalLogoDrawables.containsKey(iv)) {
                                originalLogoDrawables[iv] = current
                            }
                            iv.setImageDrawable(DbLogoDrawable(moduleAssetsProvider))
                        } else {
                            iv.invalidateDrawable(current)
                            iv.invalidate()
                        }
                    } else if (iv.drawable is DbLogoDrawable) {
                        originalLogoPaddings[iv]?.let { p -> iv.setPadding(p.left, p.top, p.right, p.bottom) }
                        originalLogoDrawables[iv]?.let { iv.setImageDrawable(it) }
                    }
                }
            } else if (child is ImageView && child.background != null) {
                applyToolbarButtonOpacityAndContour(child)
            }
            if (child is ViewGroup) reconcileToolbarButtons(child)
        }
        if (synchronized(idleViews) { group in idleViews }) {
            syncIdleViewsForClipboardBar()
        }
    }

    private fun applyToolbarButtonOpacityAndContour(view: View) {
        val opacity = DbTypeSettings.readSnapshotXposed(view.resources).toolbarIconBgOpacity
        view.background?.mutate()?.alpha = opacity
        if (DbColorOsMaterial.isSupported && DbTypeSettings.readSnapshotXposed(view.resources).hyperMaterialEnabled) {
            if (!toolbarContours.containsKey(view)) {
                val contour = ToolbarContour(view)
                toolbarContours[view] = contour
                view.addOnLayoutChangeListener(contour)
                view.overlay.add(contour)
            }
        }
    }

    /** 将豆包原生顶部剪贴板复制提示栏融进液态玻璃底板，并直接联动隐藏/恢复所有 CandidateIdleView 避免叠字。 */
    private fun hookToolbarClipboardView() {
        runCatching {
            val clipClass = loadClassOrNull(TOOLBAR_CLIPBOARD_VIEW) ?: run {
                Log.i("Skip: ToolbarClipboardLayoutImpl not found")
                return
            }
            clipClass.declaredMethods.filter {
                it.name == "onAttachedToWindow" || it.name == "getView" ||
                    it.name == "l" || it.name == "m" || it.name == "n"
            }.forEach { method ->
                method.hookAfter { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookAfter
                    synchronized(clipboardBarViews) { clipboardBarViews.add(root) }
                    styleToolbarClipboardBar(root)
                    syncIdleViewsForClipboardBar(anchor = root)
                }
            }
            clipClass.declaredMethods.filter {
                it.name == "onDetachedFromWindow"
            }.forEach { method ->
                method.hookBefore { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookBefore
                    syncIdleViewsForClipboardBar(excludeClipBar = root)
                    mainHandler.post { syncIdleViewsForClipboardBar() }
                }
            }
            clipClass.declaredMethods.filter {
                it.name == "dismiss" || it.name == "release" || it.name.equals("hide", ignoreCase = true)
            }.forEach { method ->
                method.hookAfter { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookAfter
                    syncIdleViewsForClipboardBar(excludeClipBar = root)
                    mainHandler.post { syncIdleViewsForClipboardBar() }
                }
            }
            runCatching {
                View::class.java.getMethod("setVisibility", Int::class.javaPrimitiveType).hookAfter { param ->
                    val view = param.thisObject as? ViewGroup ?: return@hookAfter
                    if (clipClass.isInstance(view)) {
                        val vis = param[0] as? Int ?: View.GONE
                        syncIdleViewsForClipboardBar(
                            excludeClipBar = if (vis != View.VISIBLE) view else null,
                            anchor = view
                        )
                    }
                }
            }
            Log.i("Success: Hook Doubao ToolbarClipboardLayoutImpl glass styling")
        }.onFailure {
            Log.i("Skip: ToolbarClipboardLayoutImpl hook failed (${it.message})")
        }
    }

    private fun collectIdleViewsFromAncestors(anchor: View) {
        var top: View = anchor
        var depth = 0
        while (depth < 4) {
            val parent = top.parent as? ViewGroup ?: break
            top = parent
            depth++
        }
        val root = top as? ViewGroup ?: return
        fun scan(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is ViewGroup) {
                    val cls = child.javaClass
                    if (cls.name == CANDIDATE_IDLE_VIEW || cls.simpleName == "CandidateIdleView") {
                        synchronized(idleViews) { idleViews.add(child) }
                    } else {
                        scan(child)
                    }
                }
            }
        }
        scan(root)
    }

    private fun syncIdleViewsForClipboardBar(excludeClipBar: ViewGroup? = null, anchor: View? = null) {
        if (anchor != null && synchronized(idleViews) { idleViews.isEmpty() }) {
            collectIdleViewsFromAncestors(anchor)
        }
        val shouldHide = synchronized(clipboardBarViews) {
            clipboardBarViews.any { bar ->
                bar !== excludeClipBar && bar.isAttachedToWindow && bar.visibility == View.VISIBLE
            }
        }
        if (shouldHide) {
            if (anchor != null) {
                val parent = anchor.parent as? ViewGroup
                if (parent != null) {
                    for (i in 0 until parent.childCount) {
                        val sib = parent.getChildAt(i)
                        if (sib === anchor || sib !is ViewGroup) continue
                        val cls = sib.javaClass
                        if (cls.name == CANDIDATE_IDLE_VIEW || cls.simpleName == "CandidateIdleView") {
                            synchronized(idleViews) { idleViews.add(sib) }
                        }
                    }
                }
            }
            val currentIdles = synchronized(idleViews) { idleViews.toList() }
            currentIdles.forEach { idle ->
                if (idle.alpha != 0f) idle.alpha = 0f
                synchronized(hiddenIdleViews) { hiddenIdleViews.add(idle) }
            }
        } else {
            val toRestore = synchronized(hiddenIdleViews) {
                val list = hiddenIdleViews.toList()
                hiddenIdleViews.clear()
                list
            }
            toRestore.forEach { idle ->
                if (idle.alpha != 1f) idle.alpha = 1f
            }
        }
    }

    private fun styleToolbarClipboardBar(root: ViewGroup) {
        runCatching {
            val isDark = DbTypeSettings.isHostDarkMode(root.resources)
            val dm = root.resources.displayMetrics
            fun dp(v: Float): Int = (v * dm.density).roundToInt().coerceAtLeast(1)

            // 清空根 FrameLayout 的实心背景（navigation_bar_normal），直接透出 DbWindowHooks 液态玻璃底板
            if (root.background != null) root.background = null
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child.background != null) child.background = null
            }

            val containerId = root.resources.getIdentifier("toolbar_clipboard_content_container", "id", DOUBAO_PACKAGE)
            val container = (if (containerId != 0) root.findViewById<View>(containerId) else null) ?: return
            val capsuleBg = if (isDark) 0x33FFFFFF else 0xA8FFFFFF.toInt()
            val strokeColor = if (isDark) 0x28FFFFFF else 0x1A000000
            container.background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(capsuleBg)
                setStroke(dp(0.75f), strokeColor)
            }
            val lp = container.layoutParams
            if (lp is ViewGroup.MarginLayoutParams) {
                val mh = dp(8f)
                val mv = dp(3f)
                if (lp.leftMargin != mh || lp.rightMargin != mh || lp.topMargin != mv || lp.bottomMargin != mv) {
                    lp.setMargins(mh, mv, mh, mv)
                    container.layoutParams = lp
                }
            }
            // 将内部文字与分割线同步适配深浅色调
            val dividerIds = listOf(
                "toolbar_clipboard_word_segmentation_divider",
                "toolbar_clipboard_smart_organize_divider",
                "toolbar_clipboard_close_divider"
            )
            val divColor = if (isDark) 0x26FFFFFF else 0x1F000000
            dividerIds.forEach { idName ->
                val id = root.resources.getIdentifier(idName, "id", DOUBAO_PACKAGE)
                if (id != 0) root.findViewById<View>(id)?.setBackgroundColor(divColor)
            }
            syncIdleViewsForClipboardBar(anchor = root)
        }
    }

    private fun hookDisableUpgradeTips() {
        runCatching {
            val tipsClass = loadClassOrNull(UPGRADE_TIPS_UI) ?: return
            tipsClass.declaredMethods.filter {
                it.name.contains("show", ignoreCase = true) || it.name == "setVisibility"
            }.forEach { method ->
                method.hookBefore { param ->
                    if (DbTypeSettings.readProfilesXposed().disableUpgradeTips) {
                        if (method.name == "setVisibility" && param.argumentCount == 1) {
                            param[0] = View.GONE
                        } else {
                            param.result = null
                        }
                    }
                }
            }
            Log.i("Success: Hook Doubao upgrade tips blocker")
        }.onFailure {
            Log.i("Skip: Doubao upgrade tips class not matched")
        }
    }

    private fun hookToolboxQuickEntry() {
        runCatching {
            val toolboxClass = loadClassOrNull(TOOLBOX_KEYBOARD_VIEW) ?: return
            toolboxClass.declaredMethods.filter {
                it.name == "onFinishInflate" || it.name == "onAttachedToWindow" || it.name == "onWindowVisibilityChanged"
            }.forEach { method ->
                method.hookAfter { param ->
                    val root = param.thisObject as? ViewGroup ?: return@hookAfter
                    synchronized(toolboxViews) { toolboxViews.add(root) }
                    ensureToolboxQuickEntry(root)
                }
            }
            Log.i("Success: Hook Doubao ToolboxKeyboardView quick entry")
        }.onFailure {
            Log.i("Skip: ToolboxKeyboardView quick entry unavailable")
        }
    }

    private fun refreshToolboxEntryViews() {
        val views = synchronized(toolboxViews) { toolboxViews.toList() }
        views.forEach { ensureToolboxQuickEntry(it) }
    }

    private fun ensureToolboxQuickEntry(root: ViewGroup) {
        val headerId = toolboxHeaderId.takeIf { it != 0 }
            ?: runCatching { root.resources.getIdentifier("toolbox_header_container", "id", DOUBAO_PACKAGE) }.getOrDefault(0)
                .also { toolboxHeaderId = it }
        if (headerId == 0) return
        val header = root.findViewById<FrameLayout>(headerId) ?: return
        val existing = header.findViewWithTag<TextView>(TAG_TOOLBOX_DEBUG_ENTRY)
        if (existing != null) {
            refreshToolboxEntryBadge(existing)
            return
        }
        val density = header.resources.displayMetrics.density
        val badge = TextView(header.context).apply {
            tag = TAG_TOOLBOX_DEBUG_ENTRY
            text = "DbType 调试"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val padH = (12f * density).roundToInt()
            setPadding(padH, 0, padH, 0)
            setOnClickListener { v -> openDbTypeSettings(v.context) }
        }
        refreshToolboxEntryBadge(badge)
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            (30f * density).roundToInt(),
            Gravity.CENTER
        )
        header.addView(badge, lp)
    }

    private fun refreshToolboxEntryBadge(badge: TextView) {
        val res = badge.resources
        val snapshot = DbTypeSettings.readSnapshotXposed(res)
        val brand = snapshot.appearanceColors.getValue(BRAND_COLOR_ID)
        val density = res.displayMetrics.density
        val isDark = DbTypeSettings.isHostDarkMode(res)
        val rgb = brand and 0x00FFFFFF
        badge.setTextColor(if (isDark) 0xFFF5F5F7.toInt() else 0xFF1C1C1E.toInt())
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            setColor((0x2E shl 24) or rgb)
            setStroke((1f * density).roundToInt().coerceAtLeast(1), (0x88 shl 24) or rgb)
        }
    }

    private fun hookAboutFragmentEntry() {
        runCatching {
            val fragmentClass = loadClassOrNull(ABOUT_FRAGMENT) ?: return
            fragmentClass.declaredMethods.firstOrNull {
                it.name == "onViewCreated" && it.parameterCount == 2
            }?.hookAfter { param ->
                val view = param[0] as? View ?: return@hookAfter
                val activity = view.context as? Activity ?: return@hookAfter
                val logoId = view.resources.getIdentifier("iv_logo", "id", DOUBAO_PACKAGE)
                    .takeIf { it != 0 }
                    ?: view.resources.getIdentifier("logo", "id", DOUBAO_PACKAGE)
                val target = (if (logoId != 0) view.findViewById<View>(logoId) else null) ?: view
                target.setOnClickListener {
                    openDbTypeSettings(activity)
                }
            }
            Log.i("Success: Hook Doubao AboutFragment quick entry")
        }.onFailure {
            Log.i("Skip: AboutFragment quick entry unavailable")
        }
    }

    private fun isDoubaoResource(resources: Resources, resId: Int): Boolean {
        if (resId == 0) return false
        val cache = synchronized(resourcePackageCache) {
            resourcePackageCache.getOrPut(resources) { mutableMapOf() }
        }
        synchronized(cache) { cache[resId] }?.let { return it }
        val result = runCatching {
            resources.getResourcePackageName(resId) == DOUBAO_PACKAGE
        }.getOrDefault(false)
        synchronized(cache) { cache[resId] = result }
        return result
    }

    private class ToolbarContour(view: View) : Drawable(), View.OnLayoutChangeListener {
        private val owner = WeakReference(view)
        private val contour = DbColorOsMaterial.KeyContour()
        private val outline = Outline()
        private val shapeBounds = Rect()
        private val lastBounds = Rect()
        private var lastRadius = Float.NaN
        private var path = Path()

        init {
            setBounds(0, 0, view.width, view.height)
        }

        override fun onLayoutChange(
            view: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
        ) {
            setBounds(0, 0, right - left, bottom - top)
        }

        override fun draw(canvas: Canvas) {
            val isDark = DbWindowHooks.colorOsKeyMaterialDarkMode ?: return
            val background = owner.get()?.background ?: return
            if (background.alpha == 0) return
            outline.setEmpty()
            background.getOutline(outline)
            val radius = if (outline.getRect(shapeBounds) && outline.radius > 0f) {
                outline.radius
            } else {
                val shape = background.current as? GradientDrawable ?: return
                if (shape.shape != GradientDrawable.OVAL) return
                shapeBounds.set(shape.bounds)
                -1f
            }
            if (shapeBounds.isEmpty) return
            val left = shapeBounds.left.toFloat()
            val top = shapeBounds.top.toFloat()
            val right = shapeBounds.right.toFloat()
            val bottom = shapeBounds.bottom.toFloat()
            if (lastBounds != shapeBounds || lastRadius != radius) {
                lastBounds.set(shapeBounds)
                lastRadius = radius
                path = Path().apply {
                    if (radius > 0f) addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW)
                    else addOval(left, top, right, bottom, Path.Direction.CW)
                }
            }
            contour.draw(canvas, path, left, top, right - left, bottom - top, isDark)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    fun prepareForHotReload() {
        toolbarContours.forEach { (view, contour) ->
            view.removeOnLayoutChangeListener(contour)
            view.overlay.remove(contour)
        }
        toolbarContours.clear()
        val toRestore = synchronized(hiddenIdleViews) {
            val list = hiddenIdleViews.toList()
            hiddenIdleViews.clear()
            list
        }
        toRestore.forEach { it.alpha = 1f }
        synchronized(idleViews) { idleViews.clear() }
        synchronized(candidateListViews) { candidateListViews.clear() }
        synchronized(clipboardBarViews) { clipboardBarViews.clear() }
        synchronized(toolboxViews) { toolboxViews.clear() }
        synchronized(longClickBoundLogos) { longClickBoundLogos.clear() }
        synchronized(resourcePackageCache) { resourcePackageCache.clear() }
    }
}
