package app.featherlauncher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import android.os.Bundle
import android.text.Spannable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.featherlauncher.MainActivity
import app.featherlauncher.MainViewModel
import app.featherlauncher.R
import app.featherlauncher.data.AlphabetIndex
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.databinding.FragmentHomeBinding
import app.featherlauncher.helper.AppShortcuts
import app.featherlauncher.helper.LockService
import app.featherlauncher.helper.call
import app.featherlauncher.helper.dpToPx
import app.featherlauncher.helper.expandNotificationDrawer
import app.featherlauncher.helper.getUserHandleFromString
import app.featherlauncher.helper.hideKeyboard
import app.featherlauncher.helper.hideStatusBar
import app.featherlauncher.helper.isEinkDisplay
import app.featherlauncher.helper.logFailure
import app.featherlauncher.helper.openAlarmApp
import app.featherlauncher.helper.openCalendar
import app.featherlauncher.helper.openCameraApp
import app.featherlauncher.helper.openDialerApp
import app.featherlauncher.helper.openSearch
import app.featherlauncher.helper.showKeyboard
import app.featherlauncher.helper.showPopupMenu
import app.featherlauncher.helper.showStatusBar
import app.featherlauncher.helper.showToast
import app.featherlauncher.listener.SwipeTouchListener
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeFragment : BaseFragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private val viewModel: MainViewModel by activityViewModels()

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var homeAppViews: List<TextView>
    private lateinit var favorites: HomeFavorites
    private lateinit var drawerAdapter: AppDrawerAdapter
    private lateinit var layoutManager: LinearLayoutManager
    private lateinit var sectionFocus: SectionFocus
    private var searchTextView: TextView? = null
    private var cachedIsCjkKeyboard: Boolean? = null

    private var drawerOpen = false
    private var searchVisible = false
    private var isScrubbing = false
    private var indexOutdated = false
    private var shownBattery: Int? = null
    private var indexedUsageVersion = 0
    private var drawerFlag = Constants.FLAG_LAUNCH_APP
    private var drawerCanRename = false

    private var currentApps: List<AppModel> = emptyList()
    private var currentPrivateApps: List<AppModel> = emptyList()
    private var currentPrivateAvailable = false
    private var currentPrivateLocked = true
    private var currentIndex = AlphabetIndex.Indexed<AppModel>(emptyList(), emptyList(), emptyMap())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())

        homeAppViews = listOf(
            binding.homeApp1,
            binding.homeApp2,
            binding.homeApp3,
            binding.homeApp4,
            binding.homeApp5,
            binding.homeApp6,
            binding.homeApp7,
            binding.homeApp8,
        )
        favorites = HomeFavorites(requireContext(), homeAppViews, prefs, viewModel, viewLifecycleOwner.lifecycleScope)

        initHomeTouchAndClicks()
        initDrawer()
        initAlphabetBar()
        initObservers()
        setHomeAlignment(prefs.homeAlignment)
        updateAlphabetBarVisibility()
    }

    /** Android sends this for temperature and voltage too, so redraw only when the percentage moved. */
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (_binding != null && prefs.showBattery && batteryPercent() != shownBattery) populateDateTime()
        }
    }

    override fun onPause() {
        requireContext().unregisterReceiver(batteryReceiver)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            requireContext(),
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        viewModel.refreshDefaultLauncherStatus()
        applySettings()
    }

    /** Re-sorts by usage while another app covers Home, so nothing moves in view and coming back stays fast. */
    override fun onStop() {
        super.onStop()
        if (_binding != null && indexedUsageVersion != viewModel.usage.version) rebuildDrawerIndex()
    }

    /** Settings covers Home without pausing it, so coming back arrives here and not in onResume. */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (_binding == null) return
        if (hidden) applyWallpaperColors() else applySettings()
    }

    private fun applySettings() {
        populateHomeScreen()
        updateAlphabetBarVisibility()
        drawerAdapter.updateLabelGravity(prefs.appLabelAlignment)
        searchTextView?.gravity = prefs.appLabelAlignment
        // Keep the floating button off the icons, which are on the right when names are right-aligned.
        binding.btnDrawerSearch.updateLayoutParams<FrameLayout.LayoutParams> {
            val side = if (prefs.appLabelAlignment == Gravity.END) Gravity.START else Gravity.END
            gravity = Gravity.BOTTOM or side
        }
        if (prefs.showStatusBar) requireActivity().window.showStatusBar()
        else requireActivity().window.hideStatusBar()
    }

    fun handleBackPressed(): Boolean {
        if (searchVisible && drawerFlag == Constants.FLAG_LAUNCH_APP) {
            hideSearchBar()
            return true
        }
        if (drawerOpen) {
            collapseDrawer()
            return true
        }
        return false
    }

    fun collapseDrawer() {
        if (drawerOpen) showHome()
    }

    private fun showHome() {
        if (_binding == null) return
        drawerOpen = false
        drawerAdapter.closeOpenRow()
        endScrub()
        searchVisible = false
        drawerFlag = Constants.FLAG_LAUNCH_APP
        drawerCanRename = false
        binding.drawerSearch.hideKeyboard()
        if (!binding.drawerSearch.query.isNullOrEmpty()) {
            binding.drawerSearch.setQuery("", false)
        }
        binding.searchBarContainer.visibility = View.GONE
        binding.drawerRename.visibility = View.GONE
        binding.btnDrawerSearch.visibility = View.VISIBLE
        applyRecyclerPadding()
        binding.drawerContainer.visibility = View.GONE
        binding.homeContainer.visibility = View.VISIBLE
        updateAlphabetBarVisibility()
    }

    private fun openDrawer(
        flag: Int = Constants.FLAG_LAUNCH_APP,
        rename: Boolean = false,
        fromScrub: Boolean = false,
    ) {
        if (_binding == null) return
        drawerFlag = flag
        drawerCanRename = rename
        drawerAdapter.updateFlag(flag)
        binding.drawerSearch.queryHint = if (flag == Constants.FLAG_LAUNCH_APP) {
            getString(R.string.search_apps_hint)
        } else {
            getString(R.string.select_app_hint)
        }

        val wasOpen = drawerOpen
        drawerOpen = true
        binding.homeContainer.visibility = View.INVISIBLE
        binding.drawerContainer.visibility = View.VISIBLE
        updateAlphabetBarVisibility()

        if (fromScrub) {
            binding.searchBarContainer.visibility = View.GONE
            binding.btnDrawerSearch.visibility = View.GONE
            searchVisible = false
            binding.drawerSearch.hideKeyboard()
        } else {
            endScrub()
            cachedIsCjkKeyboard = null
            val openSearch = (flag != Constants.FLAG_LAUNCH_APP) || (!wasOpen && prefs.autoShowKeyboard)
            if (openSearch) {
                showSearchBar(openKeyboard = !wasOpen && (prefs.autoShowKeyboard || rename))
            } else {
                binding.searchBarContainer.visibility = View.GONE
                binding.btnDrawerSearch.visibility = View.VISIBLE
                searchVisible = false
            }
            applyRecyclerPadding()
            drawerAdapter.showAll { if (_binding != null) layoutManager.scrollToPositionWithOffset(0, 0) }
        }
    }

    private fun showSearchBar(openKeyboard: Boolean = true) {
        searchVisible = true
        binding.searchBarContainer.visibility = View.VISIBLE
        binding.btnDrawerSearch.visibility = View.GONE
        applyRecyclerPadding()
        layoutManager.scrollToPositionWithOffset(0, 0)
        if (openKeyboard) binding.drawerSearch.showKeyboard(true)
    }

    private fun hideSearchBar() {
        searchVisible = false
        binding.drawerSearch.hideKeyboard()
        if (!binding.drawerSearch.query.isNullOrEmpty()) {
            binding.drawerSearch.setQuery("", false)
        }
        binding.searchBarContainer.visibility = View.GONE
        binding.drawerRename.visibility = View.GONE
        binding.btnDrawerSearch.visibility = View.VISIBLE
        applyRecyclerPadding()
        layoutManager.scrollToPositionWithOffset(0, 0)
    }

    private var lastAppliedTopPad = -1
    private var lastAppliedEndPad = -1

    /**
     * Every letter lands on the same line, about a third down where the thumb reaches, even the first one.
     * The line must not depend on scrubbing, or the list would jump when the finger lifts.
     */
    private fun applyRecyclerPadding() {
        if (_binding == null) return
        val topPad = when {
            searchVisible -> 8.dpToPx()
            else -> (binding.root.height * 0.28f).toInt().coerceAtLeast(160.dpToPx()) - 36.dpToPx()
        }
        val endPad = if (prefs.alphabetBarMode != Constants.AlphabetBar.OFF) 56.dpToPx() else 0
        if (topPad == lastAppliedTopPad && endPad == lastAppliedEndPad) return
        lastAppliedTopPad = topPad
        lastAppliedEndPad = endPad
        binding.drawerRecycler.setPadding(0, topPad, endPad, 96.dpToPx())
    }

    private fun initDrawer() {
        searchTextView = binding.drawerSearch.findViewById(androidx.appcompat.R.id.search_src_text)
        searchTextView?.gravity = prefs.appLabelAlignment

        val actions = AppActions(requireContext(), prefs, viewModel)
        drawerAdapter = AppDrawerAdapter(
            flag = Constants.FLAG_LAUNCH_APP,
            appLabelGravity = prefs.appLabelAlignment,
            showIcons = prefs.showDrawerAppIcons,
            iconPack = prefs.iconPack,
            iconScope = viewLifecycleOwner.lifecycleScope,
            appClickListener = { appModel ->
                viewModel.selectedApp(appModel, drawerFlag)
                collapseDrawer()
            },
            appInfoListener = { appModel ->
                actions.showInfo(appModel)
                collapseDrawer()
            },
            appDeleteListener = actions::delete,
            appHideListener = { appModel -> actions.setHidden(appModel, hidden = true) },
            appRenameListener = actions::rename,
            isFavorite = actions::isFavorite,
            favoriteListener = actions::toggleFavorite,
            shortcutLoader = { app ->
                AppShortcuts.load(requireContext(), app.appPackage, app.activityClassName, app.user)
            },
            shortcutClickListener = { shortcut, app ->
                viewModel.launchAppShortcut(shortcut, app)
                collapseDrawer()
            },
            privateSpaceToggleListener = { viewModel.togglePrivateSpaceLock() },
            privateSpaceSettingsListener = {
                viewModel.openPrivateSpaceSettings()
                collapseDrawer()
            },
        )

        layoutManager = object : LinearLayoutManager(requireContext()) {
            override fun scrollVerticallyBy(
                dy: Int,
                recycler: RecyclerView.Recycler,
                state: RecyclerView.State,
            ): Int {
                val range = super.scrollVerticallyBy(dy, recycler, state)
                val overScroll = dy - range
                if (overScroll < -14 &&
                    !isScrubbing &&
                    binding.drawerRecycler.scrollState == RecyclerView.SCROLL_STATE_DRAGGING
                ) {
                    collapseDrawer()
                }
                return range
            }

            override fun onLayoutCompleted(state: RecyclerView.State?) {
                super.onLayoutCompleted(state)
                sectionFocus.apply()
            }
        }.apply {
            isItemPrefetchEnabled = true
            initialPrefetchItemCount = 14
        }

        sectionFocus = SectionFocus(binding.drawerRecycler)
        binding.drawerRecycler.apply {
            layoutManager = this@HomeFragment.layoutManager
            adapter = drawerAdapter
            setHasFixedSize(true)
            setItemViewCacheSize(20)
            itemAnimator = null
            if (requireContext().isEinkDisplay()) overScrollMode = View.OVER_SCROLL_NEVER
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        binding.drawerSearch.hideKeyboard()
                    }
                }
            })
        }

        binding.btnDrawerSearch.setOnClickListener { showSearchBar(openKeyboard = true) }

        binding.drawerSearch.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                if (!drawerAdapter.launchFirstMatch(query)) requireContext().openSearch(query?.trim())
                return true
            }

            override fun onQueryTextChange(newText: String): Boolean {
                val matches = drawerAdapter.filter(newText) {
                    // Without this the list keeps its old place and the best matches end up above the screen.
                    if (_binding != null && searchVisible) layoutManager.scrollToPositionWithOffset(0, 0)
                }
                launchIfOnlyMatch(newText, matches)
                binding.drawerRename.visibility =
                    if (drawerCanRename && newText.isNotBlank()) View.VISIBLE else View.GONE
                return true
            }
        })

        binding.drawerRename.setOnClickListener {
            val name = binding.drawerSearch.query?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                requireContext().showToast(R.string.type_a_new_app_name_first)
                binding.drawerSearch.showKeyboard()
                return@setOnClickListener
            }
            if (drawerFlag in Constants.FLAG_SET_HOME_APP_1..Constants.FLAG_SET_HOME_APP_8) {
                prefs.setAppName(drawerFlag, name)
                populateHomeScreen()
            }
            collapseDrawer()
        }
    }

    /** Opens the app once typing leaves a single match. A leading space turns this off. */
    private fun launchIfOnlyMatch(query: String, matches: List<AppModel>) {
        val only = matches.singleOrNull() ?: return
        if (query.isBlank() || query.startsWith(" ") || drawerFlag != Constants.FLAG_LAUNCH_APP) return
        if (isSearchComposing()) return
        // Let the text field finish this edit first; do nothing if the search moved on or closed.
        binding.root.post {
            if (_binding == null || !searchVisible || binding.drawerSearch.query.toString() != query) return@post
            viewModel.selectedApp(only, drawerFlag)
            collapseDrawer()
        }
    }

    private fun initAlphabetBar() {
        binding.alphabetWave.hapticEnabled = prefs.hapticFeedback
        binding.alphabetWave.showHomeAnchor = true
        binding.alphabetWave.listener = object : AlphabetWaveView.Listener {
            override fun onScrubStart(letter: Char) {
                drawerAdapter.closeOpenRow()
                if (letter != AlphabetIndex.HOME_SYMBOL && !drawerOpen) {
                    openDrawer(flag = Constants.FLAG_LAUNCH_APP, fromScrub = true)
                }
            }

            override fun onLetterSelected(letter: Char) {
                isScrubbing = true
                if (letter == AlphabetIndex.HOME_SYMBOL) {
                    if (drawerOpen) {
                        drawerOpen = false
                        binding.drawerSearch.hideKeyboard()
                        binding.drawerContainer.visibility = View.GONE
                        binding.homeContainer.visibility = View.VISIBLE
                        applyWallpaperColors()
                    }
                    return // The finger is still down; onScrubEnd finishes the reset.
                }
                if (!drawerOpen) {
                    openDrawer(flag = Constants.FLAG_LAUNCH_APP, fromScrub = true)
                } else {
                    binding.drawerSearch.hideKeyboard()
                    binding.searchBarContainer.visibility = View.GONE
                    binding.btnDrawerSearch.visibility = View.GONE
                    searchVisible = false
                }
                if (!binding.drawerSearch.query.isNullOrEmpty()) {
                    binding.drawerSearch.setQuery("", false)
                }
                applyRecyclerPadding()
                val section = AlphabetIndex.rangeForLetter(currentIndex, letter)
                if (section.isEmpty()) return
                sectionFocus.show(section)
                drawerAdapter.showAll {
                    if (_binding != null) layoutManager.scrollToPositionWithOffset(section.first, 0)
                }
            }

            override fun onScrubEnd(letter: Char?) {
                if (letter == null || letter == AlphabetIndex.HOME_SYMBOL) {
                    showHome()
                    return
                }
                // The section already rests in the full list; only its neighbours need to come back.
                binding.btnDrawerSearch.visibility = View.VISIBLE
                endScrub()
            }
        }
    }

    private fun endScrub() {
        isScrubbing = false
        sectionFocus.clear()
        if (indexOutdated) rebuildDrawerIndex()
    }

    private fun updateAlphabetBarVisibility() {
        if (_binding == null) return
        val mode = prefs.alphabetBarMode
        val hasLetters = currentIndex.letters.isNotEmpty()
        val showView = when (mode) {
            Constants.AlphabetBar.BOTH, Constants.AlphabetBar.AUTO_HIDE -> hasLetters
            Constants.AlphabetBar.DRAWER_ONLY -> drawerOpen && hasLetters
            else -> false
        }
        binding.alphabetWave.isVisible = showView
        binding.alphabetWave.autoHideAtRest = (mode == Constants.AlphabetBar.AUTO_HIDE && !drawerOpen)
        binding.alphabetWave.hapticEnabled = prefs.hapticFeedback
        applyRecyclerPadding()
        applyWallpaperColors()
    }

    /**
     * Home text sits straight on the wallpaper, so the wallpaper decides if it is dark or light.
     * The drawer and Settings have their own background and keep the theme's color.
     */
    private fun applyWallpaperColors() {
        val context = requireContext()
        val themeDarkText = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
            Configuration.UI_MODE_NIGHT_YES
        val homeDarkText = viewModel.wallpaperDarkText.value ?: themeDarkText
        val text = context.getColor(if (homeDarkText) R.color.black else R.color.white)
        val shadow = context.getColor(if (homeDarkText) R.color.blackInverseTrans50 else R.color.whiteInverseTrans50)

        (homeAppViews + listOf(binding.clock, binding.date, binding.firstRunTips, binding.setDefaultLauncher)).forEach {
            it.setTextColor(text)
            it.setHintTextColor(ColorUtils.setAlphaComponent(text, 0x80))
            it.setShadowLayer(3f, 0f, 1f, shadow)
        }
        binding.date.setTextColor(ColorUtils.setAlphaComponent(text, 0xCC))

        val onWallpaper = !drawerOpen && !isHidden
        val barDark = if (onWallpaper) homeDarkText else themeDarkText
        binding.alphabetWave.setLetterColor(context.getColor(if (barDark) R.color.black else R.color.white))
        val window = requireActivity().window
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = barDark
            isAppearanceLightNavigationBars = barDark
        }
    }

    private fun rebuildDrawerIndex() {
        // Letters and rows must not change under a moving finger; endScrub() catches up.
        indexOutdated = isScrubbing
        if (isScrubbing) return
        currentIndex = AlphabetIndex.build(
            apps = currentApps,
            includeSectionHeaders = prefs.showSectionHeaders,
            privateSpaceAvailable = currentPrivateAvailable,
            privateSpaceLocked = currentPrivateLocked,
            privateSpaceApps = currentPrivateApps,
            scoreOf = viewModel.usage::scoreOf,
        )
        indexedUsageVersion = viewModel.usage.version
        binding.alphabetWave.setLetters(currentIndex.letters)
        drawerAdapter.setIndexedList(currentIndex.items, binding.drawerSearch.query)
        updateAlphabetBarVisibility()
    }

    private fun initObservers() {
        if (prefs.firstSettingsOpen) {
            binding.firstRunTips.visibility = View.VISIBLE
            binding.setDefaultLauncher.visibility = View.GONE
        } else {
            binding.firstRunTips.visibility = View.GONE
        }

        viewModel.appList.observe(viewLifecycleOwner) { apps ->
            currentApps = apps.orEmpty()
            rebuildDrawerIndex()
            populateHomeScreen()
        }
        viewModel.privateSpaceAvailable.observe(viewLifecycleOwner) {
            currentPrivateAvailable = it
            rebuildDrawerIndex()
        }
        viewModel.privateSpaceLocked.observe(viewLifecycleOwner) {
            currentPrivateLocked = it
            rebuildDrawerIndex()
        }
        viewModel.privateSpaceApps.observe(viewLifecycleOwner) {
            currentPrivateApps = it.orEmpty()
            rebuildDrawerIndex()
        }
        viewModel.refreshHome.observe(viewLifecycleOwner) { populateHomeScreen() }
        viewModel.isFeatherDefault.observe(viewLifecycleOwner) { isDefault ->
            if (binding.firstRunTips.isVisible) return@observe
            binding.setDefaultLauncher.isVisible = !isDefault && !prefs.hideSetDefaultLauncher
        }
        viewModel.wallpaperDarkText.observe(viewLifecycleOwner) { applyWallpaperColors() }
        viewModel.homeAppAlignment.observe(viewLifecycleOwner) { gravity ->
            setHomeAlignment(gravity)
        }
        viewModel.toggleDateTime.observe(viewLifecycleOwner) {
            populateDateTime()
        }
    }

    private fun initHomeTouchAndClicks() {
        val context = requireContext()
        binding.homeContainer.setOnTouchListener(getHomeSwipeListener(context))
        homeAppViews.forEach { tv ->
            tv.setOnTouchListener(getHomeItemSwipeListener(context, tv))
            tv.setOnClickListener(this)
            tv.setOnLongClickListener(this)
        }
        binding.clock.setOnClickListener(this)
        binding.clock.setOnLongClickListener(this)
        binding.date.setOnClickListener(this)
        binding.date.setOnLongClickListener(this)
        binding.setDefaultLauncher.setOnClickListener(this)
        binding.setDefaultLauncher.setOnLongClickListener(this)
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.clock -> openClockApp()
            R.id.date -> openCalendarApp()
            R.id.setDefaultLauncher -> viewModel.resetLauncherLiveData.call()
            else -> {
                val slot = view.tag?.toString()?.toIntOrNull() ?: return
                homeAppClicked(slot)
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        when (view.id) {
            R.id.clock -> {
                prefs.clockAppPackage = ""
                prefs.clockAppClassName = ""
                prefs.clockAppUser = ""
                openDrawer(Constants.FLAG_SET_CLOCK_APP)
            }

            R.id.date -> {
                prefs.calendarAppPackage = ""
                prefs.calendarAppClassName = ""
                prefs.calendarAppUser = ""
                openDrawer(Constants.FLAG_SET_CALENDAR_APP)
            }

            R.id.setDefaultLauncher -> {
                prefs.hideSetDefaultLauncher = true
                binding.setDefaultLauncher.visibility = View.GONE
                if (viewModel.isFeatherDefault.value != true) {
                    requireContext().showToast(R.string.set_as_default_launcher)
                    (activity as? MainActivity)?.openSettings()
                }
            }

            else -> {
                val slot = view.tag?.toString()?.toIntOrNull() ?: return false
                if (slot in 1..8) showSlotMenu(view, slot)
            }
        }
        return true
    }

    /** Offers the app's shortcuts, another app, or removal; an empty slot goes straight to choosing an app. */
    private fun showSlotMenu(anchor: View, slot: Int) {
        val changeApp = { openDrawer(slot, rename = prefs.getAppName(slot).isNotEmpty()) }
        val packageName = prefs.getAppPackage(slot)
        if (packageName.isEmpty()) {
            changeApp()
            return
        }
        val app = AppModel.App(
            appLabel = prefs.getAppName(slot),
            key = null,
            appPackage = packageName,
            activityClassName = prefs.getAppActivityClassName(slot),
            user = getUserHandleFromString(requireContext(), prefs.getAppUser(slot)),
        )
        viewLifecycleOwner.lifecycleScope.launch {
            // Open away from the screen edge the names are aligned to.
            val menuSide = if (prefs.homeAlignment == Gravity.END) Gravity.END else Gravity.START
            // A pinned shortcut has no shortcuts of its own.
            val shortcuts = if (prefs.getIsShortcut(slot)) emptyList() else
                AppShortcuts.load(requireContext(), packageName, app.activityClassName, app.user)
            if (!isResumed || drawerOpen) return@launch // Something else opened while this was loading.
            val change = shortcuts.size
            val remove = change + 1
            anchor.showPopupMenu(gravity = menuSide, configure = { menu ->
                shortcuts.forEachIndexed { i, it -> menu.add(Menu.NONE, i, i, it.label).setIcon(it.icon) }
                menu.add(Menu.NONE, change, change, R.string.change_app).setIcon(R.drawable.ic_rename)
                menu.add(Menu.NONE, remove, remove, R.string.remove_favorite).setIcon(R.drawable.ic_star)
            }) { item ->
                when (item.itemId) {
                    change -> changeApp()
                    remove -> {
                        prefs.clearHomeSlot(slot)
                        populateHomeScreen()
                    }
                    else -> viewModel.launchAppShortcut(shortcuts[item.itemId], app)
                }
            }
        }
    }

    private fun setHomeAlignment(horizontalGravity: Int = prefs.homeAlignment) {
        val verticalGravity = prefs.homeVerticalAlignment
        binding.homeAppsLayout.gravity = horizontalGravity or verticalGravity
        binding.dateTimeLayout.gravity = horizontalGravity
        favorites.setAlignment(horizontalGravity)
    }

    private fun populateDateTime() {
        val showDate = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)
        shownBattery = if (prefs.showBattery) batteryPercent() else null
        val battery = shownBattery

        binding.clock.isVisible = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        binding.date.isVisible = showDate || battery != null
        binding.dateTimeLayout.isVisible = binding.clock.isVisible || binding.date.isVisible

        val date = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date()).replace(".,", ",")
        binding.date.text = when {
            battery == null -> date
            showDate -> getString(R.string.day_battery, date, battery)
            else -> getString(R.string.battery_percent, battery)
        }
    }

    private fun batteryPercent(): Int? =
        (requireContext().getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .takeIf { it in 0..100 }

    private fun populateHomeScreen() {
        if (_binding == null) return
        populateDateTime()
        favorites.populate()
    }

    private fun homeAppClicked(slot: Int) {
        launchAppOrShortcut(
            appName = prefs.getAppName(slot),
            packageName = prefs.getAppPackage(slot),
            activityClassName = prefs.getAppActivityClassName(slot),
            shortcutId = prefs.getShortcutId(slot),
            isShortcut = prefs.getIsShortcut(slot),
            userString = prefs.getAppUser(slot),
        )
    }

    private fun openClockApp() {
        if (prefs.clockAppPackage.isBlank()) {
            openAlarmApp(requireContext())
        } else {
            launchApp("Clock", prefs.clockAppPackage, prefs.clockAppClassName, prefs.clockAppUser)
        }
    }

    private fun openCalendarApp() {
        if (prefs.calendarAppPackage.isBlank()) {
            openCalendar(requireContext())
        } else {
            launchApp("Calendar", prefs.calendarAppPackage, prefs.calendarAppClassName, prefs.calendarAppUser)
        }
    }

    private fun openSwipeLeftApp() {
        if (!prefs.swipeLeftEnabled) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeLeft,
            packageName = prefs.appPackageSwipeLeft,
            activityClassName = prefs.appActivityClassNameSwipeLeft,
            shortcutId = prefs.shortcutIdSwipeLeft,
            isShortcut = prefs.isShortcutSwipeLeft,
            userString = prefs.appUserSwipeLeft,
            fallback = { openCameraApp(requireContext()) },
        )
    }

    private fun openSwipeRightApp() {
        if (!prefs.swipeRightEnabled) return
        launchAppOrShortcut(
            appName = prefs.appNameSwipeRight,
            packageName = prefs.appPackageSwipeRight,
            activityClassName = prefs.appActivityClassNameRight,
            shortcutId = prefs.shortcutIdSwipeRight,
            isShortcut = prefs.isShortcutSwipeRight,
            userString = prefs.appUserSwipeRight,
            fallback = { openDialerApp(requireContext()) },
        )
    }

    private fun launchAppOrShortcut(
        appName: String,
        packageName: String,
        activityClassName: String?,
        shortcutId: String?,
        isShortcut: Boolean,
        userString: String,
        fallback: (() -> Unit)? = null,
    ) {
        if (appName.isEmpty()) {
            requireContext().showToast(R.string.long_press_to_select_app)
            return
        }
        if (isShortcut && !shortcutId.isNullOrEmpty()) {
            viewModel.selectedApp(
                AppModel.PinnedShortcut(
                    shortcutId = shortcutId,
                    appLabel = appName,
                    user = getUserHandleFromString(requireContext(), userString),
                    key = null,
                    appPackage = packageName,
                ),
                Constants.FLAG_LAUNCH_APP,
            )
        } else if (packageName.isNotEmpty()) {
            launchApp(appName, packageName, activityClassName, userString)
        } else {
            fallback?.invoke()
        }
    }

    private fun launchApp(appName: String, pkg: String, className: String?, userString: String) {
        viewModel.selectedApp(
            AppModel.App(
                appLabel = appName,
                key = null,
                appPackage = pkg,
                activityClassName = className,
                user = getUserHandleFromString(requireContext(), userString),
            ),
            Constants.FLAG_LAUNCH_APP,
        )
    }

    private fun isSearchComposing(): Boolean {
        val text = searchTextView?.text as? Spannable ?: return false
        val start = BaseInputConnection.getComposingSpanStart(text)
        val end = BaseInputConnection.getComposingSpanEnd(text)
        if (start !in 0 until end) return false
        cachedIsCjkKeyboard?.let { return it }
        val result = try {
            val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val subtype = imm.currentInputMethodSubtype
            val lang = when {
                subtype == null -> ""
                subtype.languageTag.isNotEmpty() -> subtype.languageTag
                else -> @Suppress("DEPRECATION") subtype.locale
            }
            lang.startsWith("zh") || lang.startsWith("ja") || lang.startsWith("ko")
        } catch (e: Exception) {
            logFailure("isSearchComposing", e)
            false
        }
        cachedIsCjkKeyboard = result
        return result
    }

    private fun getHomeSwipeListener(context: Context): View.OnTouchListener =
        object : SwipeTouchListener(context, binding.homeContainer) {
            override fun onSwipeLeft() = openSwipeLeftApp()
            override fun onSwipeRight() = openSwipeRightApp()
            override fun onSwipeUp() = openDrawer(Constants.FLAG_LAUNCH_APP)
            override fun onSwipeDown() = expandNotificationDrawer(requireContext())
            override fun onLongClick(view: View) {
                prefs.firstSettingsOpen = false
                binding.firstRunTips.visibility = View.GONE
                (activity as? MainActivity)?.openSettings()
            }

            override fun onDoubleClick() = LockService.lockScreen()
        }

    private fun getHomeItemSwipeListener(context: Context, view: View): View.OnTouchListener =
        object : SwipeTouchListener(context, view, showPressed = true) {
            override fun onSwipeLeft() = openSwipeLeftApp()
            override fun onSwipeRight() = openSwipeRightApp()
            override fun onSwipeUp() = openDrawer(Constants.FLAG_LAUNCH_APP)
            override fun onSwipeDown() = expandNotificationDrawer(requireContext())
            override fun onLongClick(view: View) {
                this@HomeFragment.onLongClick(view)
            }

            override fun onClick(view: View) {
                this@HomeFragment.onClick(view)
            }
        }

    override fun onDestroyView() {
        searchTextView = null
        _binding = null
        super.onDestroyView()
    }
}
