package app.featherlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.UserHandle
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.bundleOf
import androidx.lifecycle.ViewModelProvider
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.databinding.ActivityMainBinding
import app.featherlauncher.helper.isDefaultLauncher
import app.featherlauncher.helper.isEinkDisplay
import app.featherlauncher.helper.isSystemAnimationsDisabled
import app.featherlauncher.helper.isTablet
import app.featherlauncher.helper.resetLauncherViaFakeActivity
import app.featherlauncher.helper.showLauncherSelector
import app.featherlauncher.ui.AppDrawerFragment
import app.featherlauncher.ui.HomeFragment
import app.featherlauncher.ui.SettingsFragment

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var binding: ActivityMainBinding
    private var profileReceiver: BroadcastReceiver? = null
    private var launcherAppsCallback: LauncherApps.Callback? = null
    private var createdNightMode = Configuration.UI_MODE_NIGHT_UNDEFINED
    private var themeChangePending = false

    override fun attachBaseContext(context: Context) {
        // Override only the text size. A full copy would freeze the light/dark mode of this moment.
        val newConfig = Configuration()
        newConfig.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(newConfig)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        if (isEinkDisplay()) prefs.appTheme = AppCompatDelegate.MODE_NIGHT_NO
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
        super.onCreate(savedInstanceState)
        createdNightMode = nightMode()

        applyFontOverlay()
        if (isEinkDisplay() || isSystemAnimationsDisabled()) {
            theme.applyStyle(R.style.NoAnimationOverlay, true)
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[MainViewModel::class.java]

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, HomeFragment(), TAG_HOME)
                .commit()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (supportFragmentManager.backStackEntryCount > 0) {
                    supportFragmentManager.popBackStack()
                    return
                }
                // Never exit the home screen on back press.
                homeFragment()?.handleBackPressed()
            }
        })

        if (prefs.firstOpen) {
            prefs.firstOpen = false
            viewModel.setDefaultClockApp()
        }

        viewModel.resetLauncherLiveData.observe(this) {
            if (isDefaultLauncher() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                resetLauncherViaFakeActivity()
            } else {
                showLauncherSelector(Constants.REQUEST_CODE_LAUNCHER_SELECTOR)
            }
        }

        viewModel.ensureLoaded()
        registerLauncherAppsCallback()
        setupOrientation()
        window.addFlags(FLAG_LAYOUT_NO_LIMITS)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            profileReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    viewModel.isPrivateSpaceToggling = false
                    viewModel.reloadPrivateSpace()
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            }
            registerReceiver(profileReceiver, filter)
        }
    }

    private fun applyFontOverlay() {
        val styleRes = when (prefs.fontFamily) {
            Constants.Font.MONOSPACE -> R.style.FontOverlayMonospace
            Constants.Font.SERIF -> R.style.FontOverlaySerif
            Constants.Font.SANS -> R.style.FontOverlaySans
            else -> R.style.FontOverlaySansLight
        }
        theme.applyStyle(styleRes, true)
        if (prefs.fontFamily == Constants.Font.SANS_LIGHT && prefs.boldFont) {
            theme.applyStyle(R.style.FontOverlaySans, true)
        }
    }

    fun openSettings() {
        if (supportFragmentManager.findFragmentByTag(TAG_SETTINGS) != null) return
        val tx = supportFragmentManager.beginTransaction()
        if (!isSystemAnimationsDisabled() && !isEinkDisplay()) {
            tx.setCustomAnimations(R.anim.fade_enter, R.anim.fade_exit, R.anim.fade_enter, R.anim.fade_exit)
        }
        supportFragmentManager.findFragmentByTag(TAG_HOME)?.let { tx.hide(it) }
        tx.add(R.id.fragmentContainer, SettingsFragment(), TAG_SETTINGS)
            .addToBackStack(TAG_SETTINGS)
            .commit()
    }

    fun openAppPicker(flag: Int, rename: Boolean = false) {
        val fragment = AppDrawerFragment().apply {
            arguments = bundleOf(
                Constants.Key.FLAG to flag,
                Constants.Key.RENAME to rename,
            )
        }
        val tx = supportFragmentManager.beginTransaction()
        if (!isSystemAnimationsDisabled() && !isEinkDisplay()) {
            tx.setCustomAnimations(R.anim.fade_enter, R.anim.fade_exit, R.anim.fade_enter, R.anim.fade_exit)
        }
        supportFragmentManager.fragments.lastOrNull { it.isVisible }?.let { tx.hide(it) }
        tx.add(R.id.fragmentContainer, fragment, TAG_PICKER)
            .addToBackStack(TAG_PICKER)
            .commit()
    }

    override fun onResume() {
        super.onResume()
        viewModel.isPrivateSpaceToggling = false
        // Rescans only if the first load failed; otherwise LauncherApps.Callback keeps the cache current.
        viewModel.ensureLoaded()
    }

    override fun onStop() {
        // While restarting to apply a theme or font, stay on the screen the user is on.
        if (isChangingConfigurations) homeFragment()?.collapseDrawer() else backToHomeScreen()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        backToHomeScreen()
        super.onUserLeaveHint()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        backToHomeScreen()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (nightMode() != createdNightMode) restartForTheme()
    }

    fun setAppTheme(mode: Int) {
        prefs.appTheme = mode
        AppCompatDelegate.setDefaultNightMode(mode)
        restartForTheme()
    }

    /** Colors are resolved while views are created, so a new theme needs one (and only one) restart. */
    private fun restartForTheme() {
        if (themeChangePending) return
        themeChangePending = true
        recreate()
    }

    private fun nightMode(): Int = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK

    private fun homeFragment(): HomeFragment? =
        supportFragmentManager.findFragmentByTag(TAG_HOME) as? HomeFragment

    private fun backToHomeScreen() {
        if (viewModel.isPrivateSpaceToggling) return
        if (supportFragmentManager.backStackEntryCount > 0 && !supportFragmentManager.isStateSaved) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE,
            )
        }
        homeFragment()?.collapseDrawer()
    }

    private fun registerLauncherAppsCallback() {
        val launcherApps = getSystemService(LauncherApps::class.java)
        launcherAppsCallback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                viewModel.onPackageRemoved(packageName, user)
            }

            override fun onPackageAdded(packageName: String, user: UserHandle) {
                viewModel.onPackageChanged(packageName)
            }

            override fun onPackageChanged(packageName: String, user: UserHandle) {
                viewModel.onPackageChanged(packageName)
            }

            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {
                packageNames.forEach { viewModel.onPackageChanged(it) }
            }

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {
                packageNames.forEach { viewModel.onPackageChanged(it) }
            }

            override fun onShortcutsChanged(
                packageName: String,
                shortcuts: MutableList<ShortcutInfo>,
                user: UserHandle,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
                viewModel.onShortcutsChanged(packageName, shortcuts.filter { it.isPinned }.map { it.id }, user)
            }
        }
        launcherApps.registerCallback(launcherAppsCallback!!)
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun setupOrientation() {
        if (isTablet(this) || Build.VERSION.SDK_INT == Build.VERSION_CODES.O) return
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onDestroy() {
        launcherAppsCallback?.let {
            runCatching { getSystemService(LauncherApps::class.java).unregisterCallback(it) }
        }
        profileReceiver?.let {
            runCatching { unregisterReceiver(it) }
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == Constants.REQUEST_CODE_LAUNCHER_SELECTOR && resultCode == Activity.RESULT_OK) {
            resetLauncherViaFakeActivity()
        }
    }

    companion object {
        private const val TAG_HOME = "home"
        private const val TAG_SETTINGS = "settings"
        private const val TAG_PICKER = "picker"
    }
}
