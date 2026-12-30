package app.featherlauncher.ui

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.text.Spannable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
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
import app.featherlauncher.helper.Icons
import app.featherlauncher.helper.deletePinnedShortcut
import app.featherlauncher.helper.dpToPx
import app.featherlauncher.helper.expandNotificationDrawer
import app.featherlauncher.helper.getUserHandleFromString
import app.featherlauncher.helper.hideKeyboard
import app.featherlauncher.helper.hideStatusBar
import app.featherlauncher.helper.isEinkDisplay
import app.featherlauncher.helper.isSystemApp
import app.featherlauncher.helper.openAlarmApp
import app.featherlauncher.helper.openAppInfo
import app.featherlauncher.helper.openCalendar
import app.featherlauncher.helper.openCameraApp
import app.featherlauncher.helper.openDialerApp
import app.featherlauncher.helper.openSearch
import app.featherlauncher.helper.showKeyboard
import app.featherlauncher.helper.showStatusBar
import app.featherlauncher.helper.showToast
import app.featherlauncher.helper.uninstall
import app.featherlauncher.listener.OnSwipeTouchListener
import app.featherlauncher.listener.ViewSwipeTouchListener
import kotlinx.coroutines.Job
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

    private val homeIconJobs = HashMap<Int, Job>(8)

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

        initHomeTouchAndClicks()
        initDrawer()
        initAlphabetBar()
        initObservers()
        setHomeAlignment(prefs.homeAlignment)
        updateAlphabetBarVisibility()
    }

    override fun onResume() {
        super.onResume()
        populateHomeScreen(false)
        viewModel.refreshDefaultLauncherStatus()
        updateAlphabetBarVisibility()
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
        if (!drawerOpen || _binding == null) return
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
        try {
            searchTextView = binding.drawerSearch.findViewById(androidx.appcompat.R.id.search_src_text)
            searchTextView?.gravity = prefs.appLabelAlignment
        } catch (_: Exception) {
        }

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
                openAppInfo(requireContext(), appModel.user ?: Process.myUserHandle(), appModel.appPackage)
                collapseDrawer()
            },
            appDeleteListener = { appModel -> handleDeleteApp(appModel) },
            appHideListener = { appModel -> handleHideApp(appModel) },
            appRenameListener = { appModel, renameLabel ->
                val id = when (appModel) {
                    is AppModel.PinnedShortcut -> appModel.identity
                    is AppModel.App -> appModel.appPackage
                    else -> return@AppDrawerAdapter
                }
                prefs.setAppRenameLabel(id, renameLabel)
                viewModel.reloadApps()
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
                if (drawerAdapter.itemCount == 0) {
                    requireContext().openSearch(query?.trim())
                } else {
                    drawerAdapter.launchFirstInList()
                }
                return true
            }

            override fun onQueryTextChange(newText: String): Boolean {
                drawerAdapter.allowAutoLaunch = !isSearchComposing()
                drawerAdapter.filter.filter(newText)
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
                populateHomeScreen(false)
            }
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
                    return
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
                    collapseDrawer()
                    return
                }
                // On finger lift, seamlessly restore full scrollable A–Z list anchored cleanly at the scrubbed letter.
                binding.btnDrawerSearch.visibility = View.VISIBLE
                applyRecyclerPadding(scrubFocus = false, topBarShown = false)
                drawerAdapter.setIndexedList(currentIndex.items)
                val pos = AlphabetIndex.resolvePosition(currentIndex, letter) ?: 0
                binding.drawerRecycler.post {
                    if (_binding != null) layoutManager.scrollToPositionWithOffset(pos, 56.dpToPx())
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
            populateHomeScreen(false)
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
        viewModel.refreshHome.observe(viewLifecycleOwner) { appCountUpdated ->
            populateHomeScreen(appCountUpdated == true)
        }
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
        homeAppViews.forEach { it.gravity = horizontalGravity or Gravity.CENTER_VERTICAL }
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

    private fun populateHomeScreen(appCountUpdated: Boolean) {
        if (_binding == null) return
        if (appCountUpdated) {
            homeAppViews.forEach { it.visibility = View.GONE }
        }
        populateDateTime()

        val count = prefs.homeAppsNum
        for (i in 0 until count) {
            val slot = i + 1
            val tv = homeAppViews[i]
            tv.visibility = View.VISIBLE
            bindHomeSlot(tv, slot)
        }
    }

    private fun bindHomeSlot(textView: TextView, slot: Int) {
        val appName = prefs.getAppName(slot)
        val pkg = prefs.getAppPackage(slot)
        val userString = prefs.getAppUser(slot)
        val isShortcut = prefs.getIsShortcut(slot)
        val shortcutId = prefs.getShortcutId(slot)
        val className = prefs.getAppActivityClassName(slot).ifBlank { null }

        if (pkg.isEmpty() || !viewModel.isFavoritePresent(pkg, userString, isShortcut, shortcutId)) {
            if (pkg.isNotEmpty()) prefs.clearHomeSlot(slot)
            textView.text = ""
            textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
            homeIconJobs.remove(slot)?.cancel()
            return
        }

        textView.text = appName
        if (!prefs.showHomeAppIcons) {
            textView.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
            homeIconJobs.remove(slot)?.cancel()
            return
        }

        val user = getUserHandleFromString(requireContext(), userString)
        val pack = prefs.iconPack
        val key = Icons.cacheKey(pack, pkg, className, user)
        val sizePx = 38.dpToPx()
        textView.compoundDrawablePadding = 18.dpToPx()

        val cached = Icons.getCached(key)
        if (cached != null) {
            homeIconJobs.remove(slot)?.cancel()
            textView.setCompoundDrawablesRelative(
                Icons.sizedDrawable(resources, cached, sizePx),
                null,
                null,
                null,
            )
            return
        }

        homeIconJobs.remove(slot)?.cancel()
        homeIconJobs[slot] = viewLifecycleOwner.lifecycleScope.launch {
            val bmp = Icons.load(
                context = requireContext(),
                packageName = pkg,
                className = className,
                user = user,
                label = appName,
                pack = pack,
            )
            if (_binding != null && prefs.getAppPackage(slot) == pkg) {
                textView.setCompoundDrawablesRelative(
                    Icons.sizedDrawable(resources, bmp, sizePx),
                    null,
                    null,
                    null,
                )
            }
        }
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

    private fun handleDeleteApp(appModel: AppModel) {
        when (appModel) {
            is AppModel.PinnedShortcut -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    requireContext().deletePinnedShortcut(appModel.appPackage, appModel.shortcutId, appModel.user)
                }
            }

            is AppModel.App -> {
                if (appModel.user != Process.myUserHandle()) {
                    openAppInfo(requireContext(), appModel.user, appModel.appPackage)
                } else if (requireContext().isSystemApp(appModel.appPackage, appModel.user)) {
                    requireContext().showToast(R.string.system_app_cannot_delete)
                    openAppInfo(requireContext(), appModel.user, appModel.appPackage)
                } else {
                    requireContext().uninstall(appModel.appPackage)
                }
            }

            else -> Unit
        }
    }

    private fun handleHideApp(appModel: AppModel) {
        if (appModel is AppModel.PinnedShortcut) {
            requireContext().showToast(R.string.cannot_hide_shortcut)
            return
        }
        val user = appModel.user ?: Process.myUserHandle()
        val updated = prefs.hiddenApps.toMutableSet()
        updated.add("${appModel.appPackage}|$user")
        prefs.hiddenApps = updated
        viewModel.reloadApps()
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
        } catch (_: Exception) {
            false
        }
        cachedIsCjkKeyboard = result
        return result
    }

    private fun getHomeSwipeListener(context: Context): View.OnTouchListener =
        object : OnSwipeTouchListener(context) {
            override fun onSwipeLeft() = openSwipeLeftApp()
            override fun onSwipeRight() = openSwipeRightApp()
            override fun onSwipeUp() = openDrawer(Constants.FLAG_LAUNCH_APP)
            override fun onSwipeDown() = expandNotificationDrawer(requireContext())
            override fun onLongClick() {
                prefs.firstSettingsOpen = false
                binding.firstRunTips.visibility = View.GONE
                (activity as? MainActivity)?.openSettings()
            }
        }

    private fun getHomeItemSwipeListener(context: Context, view: View): View.OnTouchListener =
        object : ViewSwipeTouchListener(context, view) {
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
        homeIconJobs.values.forEach { it.cancel() }
        homeIconJobs.clear()
        searchTextView = null
        _binding = null
        super.onDestroyView()
    }
}
