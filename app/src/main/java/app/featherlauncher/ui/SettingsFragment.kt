package app.featherlauncher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import app.featherlauncher.BuildConfig
import app.featherlauncher.MainActivity
import app.featherlauncher.MainViewModel
import app.featherlauncher.R
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.databinding.DialogTextSizeBinding
import app.featherlauncher.databinding.FragmentSettingsBinding
import app.featherlauncher.helper.call
import app.featherlauncher.helper.FeatherDialog
import app.featherlauncher.helper.Icons
import app.featherlauncher.helper.LockService
import app.featherlauncher.helper.createDialog
import app.featherlauncher.helper.getColorFromAttr
import app.featherlauncher.helper.hideStatusBar
import app.featherlauncher.helper.isTablet
import app.featherlauncher.helper.openAppInfo
import app.featherlauncher.helper.showPopupMenu
import app.featherlauncher.helper.showStatusBar
import app.featherlauncher.helper.showToast
import java.util.Locale
import kotlin.math.roundToInt

class SettingsFragment : BaseFragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private val viewModel: MainViewModel by activityViewModels()

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private var dialog: FeatherDialog? = null
    private var pendingTextSizeScale: Float = -1f

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        viewModel.refreshDefaultLauncherStatus()

        binding.homeAppsNum.text = prefs.homeAppsNum.toString()
        populateAlphabetBar()
        populateSectionHeaders()
        populateHaptics()
        populateKeyboardText()
        populateAppThemeText()
        populateTextSize()
        populateBoldFont()
        populateFont()
        populateAppIcons()
        populateIconPack()
        populateAlignment()
        populateStatusBar()
        populateDateTime()
        populateBattery()
        populateSwipeApps()

        initClickListeners()
        initObservers()
    }

    /** The lock service is switched in Android's settings, so read it again after coming back. */
    override fun onResume() {
        super.onResume()
        populateDoubleTapLock()
    }

    private fun initClickListeners() = with(binding) {
        headerTitle.setOnClickListener(this@SettingsFragment)
        appInfo.setOnClickListener(this@SettingsFragment)
        setLauncher.setOnClickListener(this@SettingsFragment)
        hiddenAppsRow.setOnClickListener(this@SettingsFragment)

        homeAppsNum.setOnClickListener(this@SettingsFragment)
        dateTime.setOnClickListener(this@SettingsFragment)
        battery.setOnClickListener(this@SettingsFragment)
        alignment.setOnClickListener(this@SettingsFragment)
        alignment.setOnLongClickListener(this@SettingsFragment)

        alphabetBar.setOnClickListener(this@SettingsFragment)
        sectionHeaders.setOnClickListener(this@SettingsFragment)
        hapticsValue.setOnClickListener(this@SettingsFragment)
        autoShowKeyboard.setOnClickListener(this@SettingsFragment)

        statusBar.setOnClickListener(this@SettingsFragment)
        appThemeText.setOnClickListener(this@SettingsFragment)
        appThemeText.setOnLongClickListener(this@SettingsFragment)
        fontFamily.setOnClickListener(this@SettingsFragment)
        boldFont.setOnClickListener(this@SettingsFragment)
        textSizeValue.setOnClickListener(this@SettingsFragment)
        appIconsHome.setOnClickListener(this@SettingsFragment)
        appIconsDrawer.setOnClickListener(this@SettingsFragment)
        iconPack.setOnClickListener(this@SettingsFragment)

        swipeLeftApp.setOnClickListener(this@SettingsFragment)
        swipeRightApp.setOnClickListener(this@SettingsFragment)
        swipeLeftApp.setOnLongClickListener(this@SettingsFragment)
        swipeRightApp.setOnLongClickListener(this@SettingsFragment)

        doubleTapLock.setOnClickListener(this@SettingsFragment)

        backupSave.setOnClickListener(this@SettingsFragment)
        backupLoad.setOnClickListener(this@SettingsFragment)
    }

    private fun initObservers() {
        viewModel.isFeatherDefault.observe(viewLifecycleOwner) { isDefault ->
            binding.setLauncher.text = getString(
                if (isDefault) R.string.change_default_launcher else R.string.set_as_default_launcher
            )
        }
        viewModel.homeAppAlignment.observe(viewLifecycleOwner) { populateAlignment() }
        viewModel.updateSwipeApps.observe(viewLifecycleOwner) { populateSwipeApps() }
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.headerTitle, R.id.hiddenAppsRow -> showHiddenApps()
            R.id.appInfo -> openAppInfo(requireContext(), Process.myUserHandle(), BuildConfig.APPLICATION_ID)
            R.id.setLauncher -> viewModel.resetLauncherLiveData.call()

            R.id.homeAppsNum -> showHomeAppsNumMenu(view)
            R.id.dateTime -> showDateTimeMenu(view)
            R.id.battery -> toggleBattery()
            R.id.alignment -> showAlignmentMenu(view)

            R.id.alphabetBar -> showAlphabetBarMenu(view)
            R.id.sectionHeaders -> toggleSectionHeaders()
            R.id.hapticsValue -> toggleHaptics()
            R.id.autoShowKeyboard -> toggleAutoKeyboard()

            R.id.statusBar -> toggleStatusBar()
            R.id.appThemeText -> showAppThemeMenu(view, showSystem = true)
            R.id.fontFamily -> showFontMenu(view)
            R.id.boldFont -> toggleBoldFont()
            R.id.textSizeValue -> showTextSizeDialog()
            R.id.appIconsHome -> toggleHomeIcons()
            R.id.appIconsDrawer -> toggleDrawerIcons()
            R.id.iconPack -> showIconPackMenu(view)

            R.id.doubleTapLock -> toggleDoubleTapLock()

            R.id.backupSave -> (activity as? MainActivity)?.saveBackup()
            R.id.backupLoad -> confirmLoadBackup()

            R.id.swipeLeftApp -> {
                if (prefs.swipeLeftEnabled) (activity as? MainActivity)?.openAppPicker(Constants.FLAG_SET_SWIPE_LEFT_APP)
                else requireContext().showToast(R.string.long_press_to_enable)
            }

            R.id.swipeRightApp -> {
                if (prefs.swipeRightEnabled) (activity as? MainActivity)?.openAppPicker(Constants.FLAG_SET_SWIPE_RIGHT_APP)
                else requireContext().showToast(R.string.long_press_to_enable)
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        when (view.id) {
            R.id.alignment -> {
                prefs.appLabelAlignment = prefs.homeAlignment
                requireContext().showToast(R.string.alignment_changed)
            }

            R.id.appThemeText -> showAppThemeMenu(view, showSystem = true)
            R.id.swipeLeftApp -> {
                prefs.swipeLeftEnabled = !prefs.swipeLeftEnabled
                populateSwipeApps()
            }

            R.id.swipeRightApp -> {
                prefs.swipeRightEnabled = !prefs.swipeRightEnabled
                populateSwipeApps()
            }
        }
        return true
    }

    private fun toggleDoubleTapLock() {
        if (LockService.isOn(requireContext())) {
            if (LockService.turnOff()) binding.doubleTapLock.setText(R.string.off) else openAccessibilitySettings()
            return
        }
        dialog?.dismiss()
        dialog = requireContext().createDialog(
            title = R.string.double_tap_lock,
            action = R.string.open_settings,
            message = R.string.double_tap_lock_message,
            onAction = ::openAccessibilitySettings,
        ).also { it.showRespectingStatusBar() }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun confirmLoadBackup() {
        dialog?.dismiss()
        dialog = requireContext().createDialog(
            title = R.string.backup_load,
            action = R.string.backup_choose_file,
            message = R.string.backup_load_message,
            onAction = { (activity as? MainActivity)?.loadBackup() },
        ).also { it.showRespectingStatusBar() }
    }

    private fun showHiddenApps() {
        if (prefs.hiddenApps.isEmpty()) {
            requireContext().showToast(R.string.no_hidden_apps)
            return
        }
        (activity as? MainActivity)?.openAppPicker(Constants.FLAG_HIDDEN_APPS)
    }

    private fun showHomeAppsNumMenu(anchor: View) {
        anchor.showPopupMenu(configure = { menu ->
            for (n in 0..8) menu.add(Menu.NONE, n, n, n.toString())
        }) { item ->
            prefs.homeAppsNum = item.itemId
            binding.homeAppsNum.text = item.itemId.toString()
            viewModel.notifyRefreshHome(appCountUpdated = true)
        }
    }

    private fun showDateTimeMenu(anchor: View) {
        anchor.showPopupMenu(R.menu.date_time) { item ->
            prefs.dateTimeVisibility = when (item.itemId) {
                R.id.dateTimeOn -> Constants.DateTime.ON
                R.id.dateOnly -> Constants.DateTime.DATE_ONLY
                else -> Constants.DateTime.OFF
            }
            populateDateTime()
            viewModel.notifyToggleDateTime()
        }
    }

    private fun toggleBattery() {
        prefs.showBattery = !prefs.showBattery
        populateBattery()
        viewModel.notifyToggleDateTime()
    }

    private fun showAlignmentMenu(anchor: View) {
        anchor.showPopupMenu(R.menu.alignment) { item ->
            when (item.itemId) {
                R.id.alignmentLeft -> updateHorizontalAlignment(Gravity.START)
                R.id.alignmentCenter -> updateHorizontalAlignment(Gravity.CENTER)
                R.id.alignmentRight -> updateHorizontalAlignment(Gravity.END)
                R.id.alignmentTop -> updateVerticalAlignment(Gravity.TOP)
                R.id.alignmentMiddle -> updateVerticalAlignment(Gravity.CENTER_VERTICAL)
                R.id.alignmentBottom -> updateVerticalAlignment(Gravity.BOTTOM)
            }
        }
    }

    private fun updateHorizontalAlignment(gravity: Int) {
        prefs.appLabelAlignment = gravity
        viewModel.updateHomeAlignment(gravity)
    }

    private fun updateVerticalAlignment(gravity: Int) {
        prefs.homeVerticalAlignment = gravity
        viewModel.updateHomeAlignment(prefs.homeAlignment)
    }

    private fun showAlphabetBarMenu(anchor: View) {
        anchor.showPopupMenu(configure = { menu ->
            menu.add(Menu.NONE, Constants.AlphabetBar.BOTH, 0, getString(R.string.alphabet_bar_both))
            menu.add(Menu.NONE, Constants.AlphabetBar.AUTO_HIDE, 1, getString(R.string.alphabet_bar_auto_hide))
            menu.add(Menu.NONE, Constants.AlphabetBar.DRAWER_ONLY, 2, getString(R.string.alphabet_bar_drawer_only))
            menu.add(Menu.NONE, Constants.AlphabetBar.OFF, 3, getString(R.string.off))
        }) { item ->
            prefs.alphabetBarMode = item.itemId
            populateAlphabetBar()
        }
    }

    private fun toggleSectionHeaders() {
        prefs.showSectionHeaders = !prefs.showSectionHeaders
        populateSectionHeaders()
        viewModel.reloadApps()
    }

    private fun toggleHaptics() {
        prefs.hapticFeedback = !prefs.hapticFeedback
        populateHaptics()
    }

    private fun toggleAutoKeyboard() {
        prefs.autoShowKeyboard = !prefs.autoShowKeyboard
        populateKeyboardText()
    }

    private fun toggleStatusBar() {
        prefs.showStatusBar = !prefs.showStatusBar
        populateStatusBar()
        populateBattery() // Its default follows the status bar.
    }

    private fun showAppThemeMenu(anchor: View, showSystem: Boolean) {
        anchor.showPopupMenu(
            R.menu.app_theme,
            configure = { menu -> menu.findItem(R.id.themeSystem).isVisible = showSystem },
        ) { item ->
            val mode = when (item.itemId) {
                R.id.themeLight -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.themeDark -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            if (prefs.appTheme != mode) {
                (activity as? MainActivity)?.setAppTheme(mode)
            }
        }
    }

    private fun showFontMenu(anchor: View) {
        val options = listOf(
            Constants.Font.SANS_LIGHT to R.string.font_sans_light,
            Constants.Font.SANS to R.string.font_sans,
            Constants.Font.MONOSPACE to R.string.font_monospace,
            Constants.Font.SERIF to R.string.font_serif,
        )
        anchor.showPopupMenu(configure = { menu ->
            options.forEachIndexed { i, (_, labelRes) -> menu.add(Menu.NONE, i, i, getString(labelRes)) }
        }) { item ->
            val chosen = options.getOrNull(item.itemId)?.first ?: return@showPopupMenu
            if (prefs.fontFamily != chosen) {
                prefs.fontFamily = chosen
                requireActivity().recreate()
            }
        }
    }

    private fun toggleBoldFont() {
        prefs.boldFont = !prefs.boldFont
        populateBoldFont()
        requireActivity().recreate()
    }

    private fun showTextSizeDialog() {
        var stepper: DialogTextSizeBinding? = null
        val d = requireContext().createDialog(R.string.text_size, R.string.okay) { container ->
            DialogTextSizeBinding.inflate(layoutInflater, container, false).also { stepper = it }.root
        }
        stepper?.apply {
            textSizeCurrent.text = formatScale(pendingOrCurrentScale())
            textSizeMinus.setOnClickListener { adjustScale(-0.1f, this) }
            textSizePlus.setOnClickListener { adjustScale(0.1f, this) }
        }
        d.setOnDismissListener { applyScaleIfChanged() }
        dialog?.dismiss()
        dialog = d
        d.showRespectingStatusBar()
    }

    private fun pendingOrCurrentScale(): Float =
        if (pendingTextSizeScale > 0f) pendingTextSizeScale else prefs.textSizeScale

    private fun formatScale(scale: Float): String = String.format(Locale.US, "%.1f", scale)

    private fun adjustScale(delta: Float, stepper: DialogTextSizeBinding) {
        val maxScale = if (isTablet(requireContext())) 2.0f else 1.5f
        val cur = pendingOrCurrentScale()
        val next = (((cur + delta) * 10f).roundToInt() / 10f).coerceIn(0.6f, maxScale)
        if (next == cur) return
        pendingTextSizeScale = next
        val txt = formatScale(next)
        binding.textSizeValue.text = txt
        stepper.textSizeCurrent.text = txt
    }

    private fun applyScaleIfChanged() {
        if (pendingTextSizeScale < 0f || pendingTextSizeScale == prefs.textSizeScale) {
            pendingTextSizeScale = -1f
            return
        }
        prefs.textSizeScale = pendingTextSizeScale
        pendingTextSizeScale = -1f
        activity?.takeIf { !it.isChangingConfigurations }?.recreate()
    }

    private fun toggleHomeIcons() {
        prefs.showHomeAppIcons = !prefs.showHomeAppIcons
        populateAppIcons()
        viewModel.notifyRefreshHome(false)
    }

    private fun toggleDrawerIcons() {
        prefs.showDrawerAppIcons = !prefs.showDrawerAppIcons
        populateAppIcons()
        requireActivity().recreate()
    }

    private fun showIconPackMenu(anchor: View) {
        val packs = Icons.packs(requireContext())
        anchor.showPopupMenu(configure = { menu ->
            menu.add(Menu.NONE, 0, 0, getString(R.string.icon_pack_system))
            packs.forEachIndexed { index, pack -> menu.add(Menu.NONE, index + 1, index + 1, pack.label) }
        }) { item ->
            val selected = if (item.itemId == 0) "" else packs.getOrNull(item.itemId - 1)?.packageName.orEmpty()
            if (selected != prefs.iconPack) {
                prefs.iconPack = selected
                Icons.clearCache()
                requireActivity().recreate()
            }
        }
    }

    private fun populateAlphabetBar() {
        binding.alphabetBar.text = getString(
            when (prefs.alphabetBarMode) {
                Constants.AlphabetBar.BOTH -> R.string.alphabet_bar_both
                Constants.AlphabetBar.AUTO_HIDE -> R.string.alphabet_bar_auto_hide
                Constants.AlphabetBar.DRAWER_ONLY -> R.string.alphabet_bar_drawer_only
                else -> R.string.off
            }
        )
    }

    private fun populateSectionHeaders() {
        binding.sectionHeaders.text = getString(if (prefs.showSectionHeaders) R.string.on else R.string.off)
    }

    private fun populateHaptics() {
        binding.hapticsValue.text = getString(if (prefs.hapticFeedback) R.string.on else R.string.off)
    }

    private fun populateKeyboardText() {
        binding.autoShowKeyboard.text = getString(if (prefs.autoShowKeyboard) R.string.on else R.string.off)
    }

    private fun populateStatusBar() {
        if (prefs.showStatusBar) {
            requireActivity().window.showStatusBar()
            binding.statusBar.text = getString(R.string.on)
        } else {
            requireActivity().window.hideStatusBar()
            binding.statusBar.text = getString(R.string.off)
        }
    }

    private fun populateDateTime() {
        binding.dateTime.text = getString(
            when (prefs.dateTimeVisibility) {
                Constants.DateTime.DATE_ONLY -> R.string.date
                Constants.DateTime.ON -> R.string.on
                else -> R.string.off
            }
        )
    }

    private fun populateBattery() {
        binding.battery.text = getString(if (prefs.showBattery) R.string.on else R.string.off)
    }

    private fun populateAppThemeText() {
        binding.appThemeText.text = getString(
            when (prefs.appTheme) {
                AppCompatDelegate.MODE_NIGHT_YES -> R.string.dark
                AppCompatDelegate.MODE_NIGHT_NO -> R.string.light
                else -> R.string.system_default
            }
        )
    }

    private fun populateFont() {
        binding.fontFamily.text = getString(
            when (prefs.fontFamily) {
                Constants.Font.SANS -> R.string.font_sans
                Constants.Font.MONOSPACE -> R.string.font_monospace
                Constants.Font.SERIF -> R.string.font_serif
                else -> R.string.font_sans_light
            }
        )
    }

    private fun populateBoldFont() {
        binding.boldFont.text = getString(if (prefs.boldFont) R.string.on else R.string.off)
        // Android ships only one regular weight of its monospace and serif fonts.
        binding.boldFontRow.isVisible = prefs.fontFamily in setOf(Constants.Font.SANS, Constants.Font.SANS_LIGHT)
    }

    private fun populateTextSize() {
        binding.textSizeValue.text = formatScale(prefs.textSizeScale)
    }

    private fun populateAppIcons() {
        binding.appIconsHome.text = getString(if (prefs.showHomeAppIcons) R.string.on else R.string.off)
        binding.appIconsDrawer.text = getString(if (prefs.showDrawerAppIcons) R.string.on else R.string.off)
        binding.iconPackRow.isVisible = prefs.showHomeAppIcons || prefs.showDrawerAppIcons
    }

    private fun populateIconPack() {
        val pack = prefs.iconPack
        binding.iconPack.text = if (pack.isEmpty()) {
            getString(R.string.icon_pack_system)
        } else {
            Icons.packs(requireContext()).firstOrNull { it.packageName == pack }?.label
                ?: getString(R.string.icon_pack_system)
        }
    }

    private fun populateAlignment() {
        val h = when (prefs.homeAlignment) {
            Gravity.CENTER -> getString(R.string.center)
            Gravity.END -> getString(R.string.right)
            else -> getString(R.string.left)
        }
        val v = when (prefs.homeVerticalAlignment) {
            Gravity.TOP -> getString(R.string.top)
            Gravity.BOTTOM -> getString(R.string.bottom)
            else -> getString(R.string.middle)
        }
        binding.alignment.text = "$h · $v"
    }

    private fun populateDoubleTapLock() {
        binding.doubleTapLockRow.isVisible = LockService.isSupported
        binding.doubleTapLock.setText(if (LockService.isOn(requireContext())) R.string.on else R.string.off)
    }

    private fun populateSwipeApps() {
        binding.swipeLeftApp.text = prefs.appNameSwipeLeft
        binding.swipeRightApp.text = prefs.appNameSwipeRight
        val activeColor = requireContext().getColorFromAttr(R.attr.primaryColor)
        val dimColor = requireContext().getColorFromAttr(R.attr.primaryColorTrans50)
        binding.swipeLeftApp.setTextColor(if (prefs.swipeLeftEnabled) activeColor else dimColor)
        binding.swipeRightApp.setTextColor(if (prefs.swipeRightEnabled) activeColor else dimColor)
    }

    override fun onDestroyView() {
        dialog?.dismiss()
        dialog = null
        _binding = null
        super.onDestroyView()
    }
}
