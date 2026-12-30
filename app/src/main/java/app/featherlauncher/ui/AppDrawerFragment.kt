package app.featherlauncher.ui

import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.featherlauncher.MainViewModel
import app.featherlauncher.R
import app.featherlauncher.data.AlphabetIndex
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.databinding.FragmentAppDrawerBinding
import app.featherlauncher.helper.deletePinnedShortcut
import app.featherlauncher.helper.dpToPx
import app.featherlauncher.helper.hideKeyboard
import app.featherlauncher.helper.isEinkDisplay
import app.featherlauncher.helper.isSystemApp
import app.featherlauncher.helper.openAppInfo
import app.featherlauncher.helper.showToast
import app.featherlauncher.helper.uninstall

/**
 * Lightweight standalone picker fragment used from Settings (hidden apps, swipe shortcuts).
 * Normal Home-to-Drawer launching stays zero-latency inside HomeFragment.
 */
class AppDrawerFragment : BaseFragment() {

    private lateinit var prefs: Prefs
    private lateinit var adapter: AppDrawerAdapter
    private lateinit var linearLayoutManager: LinearLayoutManager
    private val viewModel: MainViewModel by activityViewModels()

    private var _binding: FragmentAppDrawerBinding? = null
    private val binding get() = _binding!!

    private var flag = Constants.FLAG_LAUNCH_APP
    private var currentIndex = AlphabetIndex.Indexed<AppModel>(emptyList(), emptyList(), emptyMap())

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentAppDrawerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = Prefs(requireContext())
        flag = arguments?.getInt(Constants.Key.FLAG, Constants.FLAG_LAUNCH_APP) ?: Constants.FLAG_LAUNCH_APP

        binding.search.queryHint = if (flag == Constants.FLAG_HIDDEN_APPS) {
            getString(R.string.hidden_apps)
        } else {
            getString(R.string.select_app_hint)
        }
        try {
            binding.search.findViewById<TextView>(androidx.appcompat.R.id.search_src_text)?.gravity =
                prefs.appLabelAlignment
        } catch (_: Exception) {
        }

        adapter = AppDrawerAdapter(
            flag = flag,
            appLabelGravity = prefs.appLabelAlignment,
            showIcons = prefs.showDrawerAppIcons,
            iconPack = prefs.iconPack,
            iconScope = viewLifecycleOwner.lifecycleScope,
            appClickListener = { appModel ->
                viewModel.selectedApp(appModel, flag)
                parentFragmentManager.popBackStack()
            },
            appInfoListener = { appModel ->
                openAppInfo(requireContext(), appModel.user ?: Process.myUserHandle(), appModel.appPackage)
                parentFragmentManager.popBackStack()
            },
            appDeleteListener = { appModel ->
                when (appModel) {
                    is AppModel.PinnedShortcut -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                            requireContext().deletePinnedShortcut(appModel.appPackage, appModel.shortcutId, appModel.user)
                        }
                    }

                    is AppModel.App -> {
                        if (appModel.user != Process.myUserHandle() ||
                            requireContext().isSystemApp(appModel.appPackage, appModel.user)
                        ) {
                            openAppInfo(requireContext(), appModel.user, appModel.appPackage)
                        } else {
                            requireContext().uninstall(appModel.appPackage)
                        }
                    }

                    else -> Unit
                }
            },
            appHideListener = { appModel ->
                if (appModel is AppModel.PinnedShortcut) return@AppDrawerAdapter
                val user = appModel.user ?: Process.myUserHandle()
                val updated = prefs.hiddenApps.toMutableSet()
                if (flag == Constants.FLAG_HIDDEN_APPS) {
                    updated.remove("${appModel.appPackage}|$user")
                } else {
                    updated.add("${appModel.appPackage}|$user")
                }
                prefs.hiddenApps = updated
                viewModel.reloadApps()
                if (flag == Constants.FLAG_HIDDEN_APPS && updated.isEmpty()) {
                    parentFragmentManager.popBackStack()
                }
            },
            appRenameListener = { appModel, renameLabel ->
                val id = when (appModel) {
                    is AppModel.PinnedShortcut -> appModel.identity
                    is AppModel.App -> appModel.appPackage
                    else -> return@AppDrawerAdapter
                }
                prefs.setAppRenameLabel(id, renameLabel)
                viewModel.reloadApps()
            },
        )

        linearLayoutManager = LinearLayoutManager(requireContext()).apply {
            isItemPrefetchEnabled = true
            initialPrefetchItemCount = 12
        }

        binding.recyclerView.apply {
            layoutManager = linearLayoutManager
            adapter = this@AppDrawerFragment.adapter
            setHasFixedSize(true)
            setItemViewCacheSize(16)
            itemAnimator = null
            if (requireContext().isEinkDisplay()) overScrollMode = View.OVER_SCROLL_NEVER
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        binding.search.hideKeyboard()
                    }
                }
            })
        }

        binding.search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                adapter.launchFirstInList()
                return true
            }

            override fun onQueryTextChange(newText: String): Boolean {
                adapter.filter.filter(newText)
                return true
            }
        })

        binding.alphabetWave.showHomeAnchor = false
        binding.alphabetWave.hapticEnabled = prefs.hapticFeedback
        binding.alphabetWave.listener = object : AlphabetWaveView.Listener {
            override fun onScrubStart(letter: Char) {
                binding.search.hideKeyboard()
            }

            override fun onLetterSelected(letter: Char) {
                val pos = AlphabetIndex.resolvePosition(currentIndex, letter) ?: return
                linearLayoutManager.scrollToPositionWithOffset(pos, 10.dpToPx())
            }

            override fun onScrubEnd(letter: Char?) = Unit
        }

        val liveData = if (flag == Constants.FLAG_HIDDEN_APPS) viewModel.hiddenApps else viewModel.appList
        liveData.observe(viewLifecycleOwner) { apps ->
            currentIndex = AlphabetIndex.build(
                apps = apps.orEmpty(),
                includeSectionHeaders = prefs.showSectionHeaders,
            )
            binding.alphabetWave.setLetters(currentIndex.letters)
            val showBar = prefs.alphabetBarMode != Constants.AlphabetBar.OFF && currentIndex.letters.isNotEmpty()
            binding.alphabetWave.isVisible = showBar
            adapter.setIndexedList(currentIndex.items, binding.search.query)
        }
    }

    override fun onStop() {
        binding.search.hideKeyboard()
        super.onStop()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
