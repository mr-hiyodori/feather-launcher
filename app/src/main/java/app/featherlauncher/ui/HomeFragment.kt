package app.featherlauncher.ui

import android.content.Context
import android.os.BatteryManager
import android.os.Bundle
import android.text.Spannable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.SearchView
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
import app.featherlauncher.helper.showStatusBar
import app.featherlauncher.helper.showToast
import app.featherlauncher.listener.SwipeTouchListener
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
    private var searchTextView: TextView? = null
    private var cachedIsCjkKeyboard: Boolean? = null

    private var drawerOpen = false
    private var searchVisible = false
    private var isScrubbing = false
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

    override fun onResume() {
        super.onResume()
        viewModel.refreshDefaultLauncherStatus()
        applySettings()
    }

    /** Settings covers Home without pausing it, so coming back arrives here and not in onResume. */
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) applySettings()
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
        isScrubbing = false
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
        applyRecyclerPadding(scrubFocus = false)
        drawerAdapter.setIndexedList(currentIndex.items)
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
            isScrubbing = false
            applyRecyclerPadding(scrubFocus = false)
            drawerAdapter.setIndexedList(currentIndex.items)
            layoutManager.scrollToPositionWithOffset(0, 0)
            cachedIsCjkKeyboard = null
            val openSearch = (flag != Constants.FLAG_LAUNCH_APP) || (!wasOpen && prefs.autoShowKeyboard)
            if (openSearch) {
                showSearchBar(openKeyboard = !wasOpen && (prefs.autoShowKeyboard || rename))
            } else {
                binding.searchBarContainer.visibility = View.GONE
                binding.btnDrawerSearch.visibility = View.VISIBLE
                searchVisible = false
            }
        }
    }

    private fun showSearchBar(openKeyboard: Boolean = true) {
        searchVisible = true
        binding.searchBarContainer.visibility = View.VISIBLE
        binding.btnDrawerSearch.visibility = View.GONE
        applyRecyclerPadding(scrubFocus = false, topBarShown = true)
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
        applyRecyclerPadding(scrubFocus = false, topBarShown = false)
        drawerAdapter.setIndexedList(currentIndex.items)
    }

    private var lastAppliedTopPad = -1
    private var lastAppliedEndPad = -1

    private fun applyRecyclerPadding(scrubFocus: Boolean, topBarShown: Boolean = searchVisible) {
        if (_binding == null) return
        val topPad = when {
            scrubFocus -> (binding.root.height * 0.27f).toInt().coerceAtLeast(160.dpToPx())
            topBarShown -> 8.dpToPx()
            else -> 44.dpToPx()
        }
        val endPad = if (prefs.alphabetBarMode != Constants.AlphabetBar.OFF) 40.dpToPx() else 0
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
        }.apply {
            isItemPrefetchEnabled = true
            initialPrefetchItemCount = 14
        }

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
                launchIfOnlyMatch(newText, drawerAdapter.filter(newText))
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
                isScrubbing = true
                if (letter != AlphabetIndex.HOME_SYMBOL && !drawerOpen) {
                    openDrawer(flag = Constants.FLAG_LAUNCH_APP, fromScrub = true)
                }
            }

            override fun onLetterSelected(letter: Char) {
                if (letter == AlphabetIndex.HOME_SYMBOL) {
                    if (drawerOpen) {
                        drawerOpen = false
                        binding.drawerSearch.hideKeyboard()
                        binding.drawerContainer.visibility = View.GONE
                        binding.homeContainer.visibility = View.VISIBLE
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
                // Niagara-style isolated letter focus while scrubbing: zero distraction, centered in thumb zone.
                val slice = AlphabetIndex.itemsForLetter(currentIndex, letter)
                applyRecyclerPadding(scrubFocus = true, topBarShown = false)
                drawerAdapter.setIndexedList(slice)
                layoutManager.scrollToPositionWithOffset(0, 0)
            }

            override fun onScrubEnd(letter: Char?) {
                isScrubbing = false
                if (letter == null || letter == AlphabetIndex.HOME_SYMBOL) {
                    showHome()
                    return
                }
                // On finger lift, seamlessly restore full scrollable A–Z list anchored cleanly at the scrubbed letter.
                binding.btnDrawerSearch.visibility = View.VISIBLE
                applyRecyclerPadding(scrubFocus = false, topBarShown = false)
                val pos = AlphabetIndex.resolvePosition(currentIndex, letter) ?: 0
                drawerAdapter.setIndexedList(currentIndex.items) {
                    if (_binding != null && drawerOpen && !isScrubbing) {
                        layoutManager.scrollToPositionWithOffset(pos, 56.dpToPx())
                    }
                }
            }
        }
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
        applyRecyclerPadding(scrubFocus = isScrubbing)
    }

    private fun rebuildDrawerIndex() {
        currentIndex = AlphabetIndex.build(
            apps = currentApps,
            includeSectionHeaders = prefs.showSectionHeaders,
            privateSpaceAvailable = currentPrivateAvailable,
            privateSpaceLocked = currentPrivateLocked,
            privateSpaceApps = currentPrivateApps,
        )
        binding.alphabetWave.setLetters(currentIndex.letters)
        if (!isScrubbing) {
            drawerAdapter.setIndexedList(currentIndex.items, binding.drawerSearch.query)
        }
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
                if (slot in 1..8) {
                    openDrawer(slot, rename = prefs.getAppName(slot).isNotEmpty())
                }
            }
        }
        return true
    }

    private fun setHomeAlignment(horizontalGravity: Int = prefs.homeAlignment) {
        val verticalGravity = prefs.homeVerticalAlignment
        binding.homeAppsLayout.gravity = horizontalGravity or verticalGravity
        binding.dateTimeLayout.gravity = horizontalGravity
        favorites.setAlignment(horizontalGravity)
    }

    private fun populateDateTime() {
        binding.dateTimeLayout.isVisible = prefs.dateTimeVisibility != Constants.DateTime.OFF
        binding.clock.isVisible = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        binding.date.isVisible = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)

        val dateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
        var dateText = dateFormat.format(Date())
        if (!prefs.showStatusBar) {
            val battery = (requireContext().getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (battery > 0) dateText = getString(R.string.day_battery, dateText, battery)
        }
        binding.date.text = dateText.replace(".,", ",")
    }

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
