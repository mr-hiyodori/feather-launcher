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

    override fun attachBaseContext(context: Context) {
        val newConfig = Configuration(context.resources.configuration)
        newConfig.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(newConfig)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = Prefs(this)
        if (isEinkDisplay()) prefs.appTheme = AppCompatDelegate.MODE_NIGHT_NO
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
        super.onCreate(savedInstanceState)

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
                val home = supportFragmentManager.findFragmentByTag(TAG_HOME) as? HomeFragment
                if (home != null && home.handleBackPressed()) return
                // Never exit the home screen on back press.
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
        // Zero package rescanning on resume — cache invalidates via LauncherApps.Callback.
    }

    override fun onStop() {
        backToHomeScreen()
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
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
    }

    private fun backToHomeScreen() {
        if (viewModel.isPrivateSpaceToggling) return
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE,
            )
        }
        (supportFragmentManager.findFragmentByTag(TAG_HOME) as? HomeFragment)?.collapseDrawer()
    }

    private fun registerLauncherAppsCallback() {
        val launcherApps = getSystemService(LauncherApps::class.java)
        launcherAppsCallback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                viewModel.onPackageChanged(packageName)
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
                viewModel.reloadApps(debounceMs = 150L)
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
