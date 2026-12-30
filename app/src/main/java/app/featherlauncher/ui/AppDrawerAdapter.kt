package app.featherlauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.featherlauncher.R
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Constants
import app.featherlauncher.data.LabelSearch
import app.featherlauncher.databinding.AdapterAppDrawerBinding
import app.featherlauncher.databinding.AdapterPrivateSpaceHeaderBinding
import app.featherlauncher.databinding.AdapterSectionHeaderBinding
import app.featherlauncher.databinding.ItemShortcutBinding
import app.featherlauncher.helper.AppShortcut
import app.featherlauncher.helper.Icons
import app.featherlauncher.helper.hideKeyboard
import app.featherlauncher.helper.isSystemApp
import app.featherlauncher.helper.logFailure
import app.featherlauncher.helper.showKeyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AppDrawerAdapter(
    private var flag: Int,
    private var appLabelGravity: Int,
    private val showIcons: Boolean,
    private val iconPack: String,
    private val iconScope: CoroutineScope,
    private val appClickListener: (AppModel) -> Unit,
    private val appInfoListener: (AppModel) -> Unit,
    private val appDeleteListener: (AppModel) -> Unit,
    private val appHideListener: (AppModel) -> Unit,
    private val appRenameListener: (AppModel, String) -> Unit,
    private val isFavorite: (AppModel) -> Boolean = { false },
    private val favoriteListener: (AppModel) -> Unit = {},
    private val shortcutLoader: suspend (AppModel.App) -> List<AppShortcut> = { emptyList() },
    private val shortcutClickListener: (AppShortcut, AppModel.App) -> Unit = { _, _ -> },
    private val privateSpaceToggleListener: () -> Unit = {},
    private val privateSpaceSettingsListener: () -> Unit = {},
) : ListAdapter<AppModel, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        const val VIEW_TYPE_APP = 0
        const val VIEW_TYPE_SECTION_HEADER = 1
        const val VIEW_TYPE_PRIVATE_HEADER = 2

        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AppModel>() {
            override fun areItemsTheSame(oldItem: AppModel, newItem: AppModel): Boolean =
                oldItem.stableId == newItem.stableId

            override fun areContentsTheSame(oldItem: AppModel, newItem: AppModel): Boolean =
                oldItem == newItem
        }
    }

    init {
        setHasStableIds(true)
    }

    private val myUserHandle = android.os.Process.myUserHandle()

    private var fullIndexedList: List<AppModel> = emptyList()
    private var search = LabelSearch(emptyList<AppModel>()) { it.appLabel }

    fun updateFlag(newFlag: Int) {
        flag = newFlag
    }

    /** The row showing its menu or rename box; only one is open at a time. */
    private var openRow: AppViewHolder? = null

    fun closeOpenRow() {
        openRow?.closePanels()
        openRow = null
    }

    fun updateLabelGravity(gravity: Int) {
        if (appLabelGravity == gravity) return
        appLabelGravity = gravity
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long =
        getItem(position).stableId

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is AppModel.SectionHeader -> VIEW_TYPE_SECTION_HEADER
        is AppModel.PrivateSpaceHeader -> VIEW_TYPE_PRIVATE_HEADER
        else -> VIEW_TYPE_APP
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_SECTION_HEADER -> SectionHeaderViewHolder(
                AdapterSectionHeaderBinding.inflate(inflater, parent, false)
            )

            VIEW_TYPE_PRIVATE_HEADER -> PrivateSpaceHeaderViewHolder(
                AdapterPrivateSpaceHeaderBinding.inflate(inflater, parent, false)
            )

            else -> AppViewHolder(
                AdapterAppDrawerBinding.inflate(inflater, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        when (holder) {
            is SectionHeaderViewHolder -> {
                holder.bind((item as AppModel.SectionHeader).letter, appLabelGravity)
            }

            is PrivateSpaceHeaderViewHolder -> {
                holder.bind(appLabelGravity, privateSpaceToggleListener, privateSpaceSettingsListener)
            }

            is AppViewHolder -> {
                holder.bind(
                    flag = flag,
                    appLabelGravity = appLabelGravity,
                    showIcons = showIcons,
                    iconPack = iconPack,
                    iconScope = iconScope,
                    myUserHandle = myUserHandle,
                    appModel = item,
                    onPanelOpened = {
                        if (openRow !== holder) closeOpenRow()
                        openRow = holder
                    },
                    clickListener = appClickListener,
                    appDeleteListener = appDeleteListener,
                    appInfoListener = appInfoListener,
                    appHideListener = appHideListener,
                    appRenameListener = appRenameListener,
                    isFavorite = isFavorite,
                    favoriteListener = {
                        closeOpenRow()
                        favoriteListener(it)
                    },
                    shortcutLoader = shortcutLoader,
                    shortcutClickListener = shortcutClickListener,
                )
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is AppViewHolder) holder.cancelIconLoad()
        super.onViewRecycled(holder)
    }

    /** Replaces the list. A search in progress is re-applied, but never launches an app by itself. */
    fun setIndexedList(items: List<AppModel>, query: CharSequence? = null) {
        fullIndexedList = items
        val apps = items.filter { it is AppModel.App || it is AppModel.PinnedShortcut }
        search = LabelSearch(apps) { it.appLabel }
        submitList(resultsFor(query))
    }

    /** Leaves any search, then calls [onShown] with the full list in place (at once if it already is). */
    fun showAll(onShown: () -> Unit) = submitList(fullIndexedList, onShown)

    /** Shows the matches for [query] and returns them, so callers never act on an older result. */
    fun filter(query: CharSequence?, onShown: () -> Unit): List<AppModel> {
        closeOpenRow()
        return resultsFor(query).also { submitList(it, onShown) }
    }

    fun launchFirstMatch(query: CharSequence?): Boolean {
        val first = search.matches(query ?: "").firstOrNull() ?: return false
        appClickListener(first)
        return true
    }

    private fun resultsFor(query: CharSequence?): List<AppModel> =
        if (query.isNullOrBlank()) fullIndexedList else search.matches(query)

    class SectionHeaderViewHolder(private val binding: AdapterSectionHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(letter: Char, gravity: Int) {
            binding.sectionLetter.text = letter.toString()
            binding.sectionLetter.gravity = gravity
        }
    }

    class PrivateSpaceHeaderViewHolder(private val binding: AdapterPrivateSpaceHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(
            appLabelGravity: Int,
            toggleListener: () -> Unit,
            settingsListener: () -> Unit,
        ) = with(binding) {
            privateSpaceTitle.gravity = appLabelGravity
            privateSpaceTitle.setOnClickListener { toggleListener() }
            privateSpaceTitle.setOnLongClickListener {
                settingsListener()
                true
            }
        }
    }

    class AppViewHolder(private val binding: AdapterAppDrawerBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var iconJob: Job? = null
        private var boundIconKey: String? = null
        private var shortcutJob: Job? = null
        private var activeTextWatcher: TextWatcher? = null

        fun closePanels() = with(binding) {
            hideShortcuts()
            if (appHideLayout.isVisible || renameLayout.isVisible) {
                appHideLayout.visibility = View.GONE
                renameLayout.visibility = View.GONE
                appTitle.visibility = View.VISIBLE
                if (appIcon.visibility == View.INVISIBLE) appIcon.visibility = View.VISIBLE
            }
        }

        /** Adds a line under the open menu. */
        private fun addMenuRow(label: CharSequence, icon: Drawable?, gravity: Int, onClick: () -> Unit) {
            val inflater = LayoutInflater.from(itemView.context)
            val row = ItemShortcutBinding.inflate(inflater, binding.shortcutLayout, true)
            row.root.layoutDirection = binding.appRow.layoutDirection
            if (gravity == Gravity.CENTER) row.root.gravity = Gravity.CENTER
            row.shortcutLabel.textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
            row.shortcutLabel.text = label
            row.shortcutIcon.setImageDrawable(icon)
            row.root.setOnClickListener { onClick() }
            binding.shortcutLayout.isVisible = true
        }

        /** Scrolls just enough to show every line under the open menu. */
        private fun revealMenuRows() {
            itemView.post {
                itemView.requestRectangleOnScreen(Rect(0, 0, itemView.width, itemView.height), false)
            }
        }

        private fun hideShortcuts() {
            shortcutJob?.cancel()
            shortcutJob = null
            binding.shortcutLayout.removeAllViews()
            binding.shortcutLayout.visibility = View.GONE
        }

        fun cancelIconLoad() {
            iconJob?.cancel()
            iconJob = null
            boundIconKey = null
        }

        fun bind(
            flag: Int,
            appLabelGravity: Int,
            showIcons: Boolean,
            iconPack: String,
            iconScope: CoroutineScope,
            myUserHandle: UserHandle,
            appModel: AppModel,
            onPanelOpened: () -> Unit,
            clickListener: (AppModel) -> Unit,
            appDeleteListener: (AppModel) -> Unit,
            appInfoListener: (AppModel) -> Unit,
            appHideListener: (AppModel) -> Unit,
            appRenameListener: (AppModel, String) -> Unit,
            isFavorite: (AppModel) -> Boolean,
            favoriteListener: (AppModel) -> Unit,
            shortcutLoader: suspend (AppModel.App) -> List<AppShortcut>,
            shortcutClickListener: (AppShortcut, AppModel.App) -> Unit,
        ) = with(binding) {
            fun setRowContentVisible(visible: Boolean) {
                appTitle.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                appIcon.visibility = when {
                    !showIcons || appModel.appPackage.isEmpty() -> View.GONE
                    visible -> View.VISIBLE
                    else -> View.INVISIBLE
                }
            }

            appHideLayout.visibility = View.GONE
            renameLayout.visibility = View.GONE
            hideShortcuts()
            appTitle.visibility = View.VISIBLE

            appTitle.text = if (appModel.isNew) "${appModel.appLabel} •" else appModel.appLabel
            alignRow(appLabelGravity)

            val user = appModel.user ?: myUserHandle
            otherProfileIndicator.isVisible = user != myUserHandle

            // Async size-matched bitmap icon loading: zero PackageManager IPC on UI thread.
            cancelIconLoad()
            if (!showIcons || appModel.appPackage.isEmpty()) {
                appIcon.visibility = View.GONE
                appIcon.setImageDrawable(null)
            } else {
                appIcon.visibility = View.VISIBLE
                val className = (appModel as? AppModel.App)?.activityClassName
                val key = Icons.cacheKey(iconPack, appModel.appPackage, className, user)
                boundIconKey = key
                val cached = Icons.getCached(key)
                if (cached != null) {
                    appIcon.setImageBitmap(cached)
                } else {
                    appIcon.setImageDrawable(null)
                    iconJob = iconScope.launch {
                        val bmp = Icons.load(
                            context = root.context,
                            packageName = appModel.appPackage,
                            className = className,
                            user = user,
                            label = appModel.appLabel,
                            pack = iconPack,
                        )
                        if (boundIconKey == key) {
                            appIcon.setImageBitmap(bmp)
                        }
                    }
                }
            }

            appRow.setOnClickListener { clickListener(appModel) }

            appRow.setOnLongClickListener {
                if (appModel.appPackage.isNotEmpty()) {
                    onPanelOpened()
                    appDelete.alpha = if (
                        appModel is AppModel.PinnedShortcut || !root.context.isSystemApp(appModel.appPackage, user)
                    ) 1.0f else 0.5f
                    appHide.text = root.context.getString(
                        if (flag == Constants.FLAG_HIDDEN_APPS) R.string.adapter_show else R.string.adapter_hide
                    )
                    appHide.alpha = if (appModel is AppModel.PinnedShortcut) 0.5f else 1.0f
                    setRowContentVisible(false)
                    appHideLayout.visibility = View.VISIBLE
                    appRename.isVisible = flag != Constants.FLAG_HIDDEN_APPS
                    hideShortcuts()
                    if (flag == Constants.FLAG_LAUNCH_APP) {
                        val favorite = isFavorite(appModel)
                        addMenuRow(
                            label = root.context.getString(if (favorite) R.string.remove_favorite else R.string.add_favorite),
                            icon = AppCompatResources.getDrawable(
                                root.context, if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
                            ),
                            gravity = appLabelGravity,
                        ) { favoriteListener(appModel) }
                        revealMenuRows()
                    }
                    // While choosing an app for a slot, a shortcut would open something instead.
                    if (appModel is AppModel.App && flag in setOf(Constants.FLAG_LAUNCH_APP, Constants.FLAG_HIDDEN_APPS)) {
                        shortcutJob = iconScope.launch {
                            for (shortcut in shortcutLoader(appModel)) {
                                addMenuRow(shortcut.label, shortcut.icon, appLabelGravity) {
                                    shortcutClickListener(shortcut, appModel)
                                }
                            }
                            revealMenuRows()
                        }
                    }
                }
                true
            }

            appRename.setOnClickListener {
                if (appModel.appPackage.isNotEmpty()) {
                    etAppRename.hint = getOriginalAppName(etAppRename.context, appModel.appPackage, user)
                    etAppRename.setText(appModel.appLabel)
                    etAppRename.setSelectAllOnFocus(true)
                    renameLayout.visibility = View.VISIBLE
                    appHideLayout.visibility = View.GONE
                    hideShortcuts()
                    setRowContentVisible(false)
                    etAppRename.showKeyboard()
                    etAppRename.imeOptions = EditorInfo.IME_ACTION_DONE
                }
            }

            activeTextWatcher?.let { etAppRename.removeTextChangedListener(it) }
            val watcher = object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = Unit
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    etAppRename.hint = if (s.isNullOrEmpty()) {
                        getOriginalAppName(etAppRename.context, appModel.appPackage, user)
                    } else ""
                }
            }
            activeTextWatcher = watcher
            etAppRename.addTextChangedListener(watcher)

            etAppRename.setOnEditorActionListener { _, actionCode, _ ->
                if (actionCode == EditorInfo.IME_ACTION_DONE) {
                    commitRename(appModel, user, appRenameListener, ::setRowContentVisible)
                    true
                } else false
            }
            tvSaveRename.setOnClickListener {
                commitRename(appModel, user, appRenameListener, ::setRowContentVisible)
            }
            appInfo.setOnClickListener { appInfoListener(appModel) }
            appDelete.setOnClickListener { appDeleteListener(appModel) }
            appMenuClose.setOnClickListener {
                hideShortcuts()
                appHideLayout.visibility = View.GONE
                setRowContentVisible(true)
            }
            appRenameClose.setOnClickListener {
                etAppRename.hideKeyboard()
                renameLayout.visibility = View.GONE
                setRowContentVisible(true)
            }
            appHide.setOnClickListener { appHideListener(appModel) }
        }

        /** Keeps the icon next to its name: mirrored for right alignment, grouped for center. */
        @SuppressLint("RtlHardcoded")
        private fun alignRow(gravity: Int) = with(binding) {
            val centered = gravity == Gravity.CENTER
            appRow.layoutDirection = when {
                gravity != Gravity.END -> View.LAYOUT_DIRECTION_INHERIT
                itemView.layoutDirection == View.LAYOUT_DIRECTION_RTL -> View.LAYOUT_DIRECTION_LTR
                else -> View.LAYOUT_DIRECTION_RTL
            }
            appRow.gravity = if (centered) Gravity.CENTER else Gravity.CENTER_VERTICAL
            // Names keep their own reading direction, so the mirrored row needs an absolute side.
            appTitle.gravity = if (appRow.layoutDirection == View.LAYOUT_DIRECTION_RTL) Gravity.RIGHT else Gravity.LEFT
            appTitle.textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
            val params = appTitle.layoutParams as LinearLayout.LayoutParams
            val weight = if (centered) 0f else 1f
            if (params.weight != weight) {
                params.weight = weight
                params.width = if (centered) ViewGroup.LayoutParams.WRAP_CONTENT else 0
                appTitle.layoutParams = params
            }
        }

        private fun commitRename(
            appModel: AppModel,
            user: UserHandle,
            appRenameListener: (AppModel, String) -> Unit,
            setRowContentVisible: (Boolean) -> Unit,
        ) = with(binding) {
            etAppRename.hideKeyboard()
            val renameLabel = etAppRename.text?.toString()?.trim().orEmpty()
            val finalLabel = renameLabel.ifBlank {
                getOriginalAppName(etAppRename.context, appModel.appPackage, user)
            }
            if (appModel.appPackage.isNotBlank()) {
                appRenameListener(appModel, finalLabel)
            }
            renameLayout.visibility = View.GONE
            setRowContentVisible(true)
        }

        private fun getOriginalAppName(context: Context, appPackage: String, user: UserHandle): String {
            return try {
                val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
                val list = launcherApps.getActivityList(appPackage, user)
                if (list.isNotEmpty()) {
                    list.first().label.toString()
                } else {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(appPackage, 0)).toString()
                }
            } catch (e: Exception) {
                logFailure("getOriginalAppName", e)
                ""
            }
        }
    }
}
