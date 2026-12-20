package za.co.skoolswap.ui.main

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Menu
import android.view.View
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import com.bumptech.glide.Glide
import za.co.skoolswap.R
import za.co.skoolswap.common.constants.AppConstants
import za.co.skoolswap.common.constants.AppConstants.LogTags
import za.co.skoolswap.databinding.ActivityMainBinding
import za.co.skoolswap.ui.home.HomeFragment
import za.co.skoolswap.ui.navigationheader.NavigationHeaderViewModel
import za.co.skoolswap.ui.navigationheader.UserState
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import androidx.navigation.fragment.NavHostFragment
import za.co.skoolswap.data.local.datastore.AppPreferences
import za.co.skoolswap.domain.repository.AuthRepositoryInterface
import za.co.skoolswap.ui.home.HomeViewModel
import za.co.skoolswap.ui.products.ProductsFragment
import za.co.skoolswap.utils.DialogAction
import za.co.skoolswap.utils.DialogHelper
import za.co.skoolswap.utils.TermsConsent
import za.co.skoolswap.workers.WorkerManager
import jakarta.inject.Inject
import timber.log.Timber
import android.net.Uri
import android.os.Build
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private val viewHomeModel: HomeViewModel by viewModels()
    private val navHeaderViewModel: NavigationHeaderViewModel by viewModels()
    @Inject
    lateinit var appPreferences: AppPreferences
    private lateinit var navController: NavController
    @Inject
    lateinit var authRepository: AuthRepositoryInterface
    private var lastForegroundRefreshAt = 0L
    private val MIN_REFRESH_INTERVAL_MS = 30_000L
    @Inject
    lateinit var workerManager: WorkerManager
    private var introHasRouted = false

    companion object {
        private const val TAG = "MainActivity"
        private const val STATUS_BAR_LIGHT = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        private const val MIN_SEARCH_QUERY_LENGTH = 2
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = ContextCompat.getColor(this, R.color.white)

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val nightMode = resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK
        val isDark = nightMode == Configuration.UI_MODE_NIGHT_YES
        updateStatusBar()

        window.statusBarColor = if (isDark) {
            android.graphics.Color.BLACK
        } else {
            android.graphics.Color.WHITE
        }

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (isDark) {
            0
        } else {
            STATUS_BAR_LIGHT
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        navController = findNavController(R.id.nav_host_fragment_content_main)

        setSupportActionBar(binding.appBarMain.toolbar)

        setupNavigationDrawer()
        setupNavigationHeader()
        setupNavigationListener()
        observeNavigation()
        observeAuthState()
        setupPolicyFooter()
        binding.appBarMain.fab.visibility = View.GONE
        supportActionBar?.hide()
        binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)

        // If we're restoring and current destination is not intro, mark intro as routed
        if (savedInstanceState != null &&
            navController.currentDestination?.id != R.id.introFragment) {
            introHasRouted = true
        }

        if (savedInstanceState == null) {
            when (intent.getStringExtra("destination")) {
                "home" -> {
                    lifecycleScope.launch {
                        val schoolMapped = appPreferences.hasSchoolMapped()
                        if (schoolMapped) {
                            navController.navigate(R.id.action_loginFragment_to_nav_home)
                        } else {
                            navController.navigate(R.id.action_loginFragment_to_profileFragment)
                        }
                        authRepository.refreshUserProfile()
                    }
                }
                "onboarding" -> navController.navigate(R.id.viewPagerFragment)
                else -> { /* stay on loginFragment */ }
            }
        }
        applySystemBarsForDestination()
        refreshToolbarVisibility()

    }
    private val overlayBlockedDestinations = setOf(
        R.id.introFragment, R.id.loginFragment, R.id.signUpFragment,
        R.id.forgotPasswordFragment, R.id.viewPagerFragment,
        R.id.schoolOnboardingProvinceFragment, R.id.schoolOnboardingSchoolFragment
    )
    private fun setHeaderOverlay(show: Boolean) {
        val allowed = navController.currentDestination?.id !in overlayBlockedDestinations
        binding.loadingOverlay.apply {
            animate().cancel()
            if (show && allowed) {
                alpha = 1f
                visibility = View.VISIBLE
                isClickable = true
                isFocusable = true
            } else {
                alpha = 0f
                visibility = View.GONE
                isClickable = false
                isFocusable = false
            }
        }
    }
    private fun setupNavigationDrawer() {
        val drawerLayout: DrawerLayout = binding.drawerLayout
        appBarConfiguration = AppBarConfiguration(
            setOf(R.id.nav_home, R.id.nav_gallery, R.id.nav_slideshow),
            drawerLayout
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
    }
    private fun setupNavigationHeader() {
        val navView: NavigationView = binding.navView
        val headerView = navView.getHeaderView(0)

        val usernameTextView = headerView.findViewById<TextView>(R.id.usernameTextView)
        val userEmailTextView = headerView.findViewById<TextView>(R.id.userEmailTextView)
        val profileImageView = headerView.findViewById<ImageView>(R.id.profileImageView)

        Timber.tag(LogTags.UI).d("usernameTextView: ${usernameTextView != null}")
        Timber.tag(LogTags.UI).d("userEmailTextView: ${userEmailTextView != null}")
        Timber.tag(LogTags.UI).d("profileImageView: ${profileImageView != null}")

        setHeaderOverlay(false)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                navHeaderViewModel.userState.collectLatest { userState ->
                    Timber.tag(LogTags.UI).d("userState: $userState")

                    when (userState) {
                        is UserState.Loading -> {
                            Timber.tag(LogTags.UI).d("State: LOADING")
                            setHeaderOverlay(false)
                            usernameTextView.text = "Loading..."
                            userEmailTextView.text = ""
                            profileImageView.setImageResource(R.drawable.ic_user)
                            profileImageView.setColorFilter(null)
                        }
                        is UserState.Success -> {
                            Timber.tag(LogTags.UI).d("State: SUCCESS")
                            setHeaderOverlay(false)
                            usernameTextView.text = userState.name ?: AppConstants.DEFAULT_USER_NAME
                            userEmailTextView.text = userState.email ?: "Sign in to continue"

                            if (!userState.profileImageUrl.isNullOrEmpty()) {
                                Glide.with(this@MainActivity)
                                    .load(userState.profileImageUrl)
                                    .circleCrop()
                                    .placeholder(R.drawable.ic_user)
                                    .error(R.drawable.ic_user)
                                    .override(72, 72)
                                    .into(profileImageView)
                                profileImageView.setColorFilter(null)
                            } else {
                                profileImageView.setImageResource(R.drawable.ic_user)
                                val isDarkMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                                        Configuration.UI_MODE_NIGHT_YES
                                val tintColor = if (isDarkMode) {
                                    ContextCompat.getColor(this@MainActivity, R.color.white)
                                } else {
                                    ContextCompat.getColor(this@MainActivity, R.color.black)
                                }
                                profileImageView.setColorFilter(tintColor)
                            }
                        }
                        is UserState.Error -> {
                            Timber.tag(LogTags.UI).e("State: ERROR - ${userState.message}")
                            setHeaderOverlay(false)
                            usernameTextView.text = "Error"
                            userEmailTextView.text = userState.message
                            profileImageView.setImageResource(R.drawable.ic_user)
                            profileImageView.setColorFilter(null)
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("currentDestinationId", navController.currentDestination?.id ?: R.id.nav_home)
    }

    private fun showMissingContactDialog() {
        DialogHelper.showConfirmationDialog(
            context = this,
            action = DialogAction.MissingContactNumber,
            onConfirm = {
                navController.navigate(R.id.nav_profile)
            },
            onCancel = {
                Toast.makeText(this, "Please add a contact number to list items", Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun openCreateItem(fab: View) {
        fab.isEnabled = false
        lifecycleScope.launch {
            try {
                withTimeoutOrNull(3000) { authRepository.refreshUserProfile() }
                val hasContactNumber = viewModel.hasContactNumber()
                if (hasContactNumber) {
                    navController.navigate(R.id.createItemFragment)
                } else {
                    showMissingContactDialog()
                }
            } catch (e: Exception) {
                Timber.tag(LogTags.UI).e(e, "FAB click flow failed")
                Snackbar.make(binding.root, "Something went wrong, please try again", Snackbar.LENGTH_SHORT).show()
            } finally {
                fab.isEnabled = true
            }
        }
    }

    private fun setupNavigationListener() {
        val navView: NavigationView = binding.navView
        binding.appBarMain.fab.setOnClickListener { fab ->
            // Terms first, then the phone number check, then the create screen
            TermsConsent.ensureAccepted(this, onAccepted = { openCreateItem(fab) })
        }

        navView.setNavigationItemSelectedListener { menuItem ->
            when (menuItem.itemId) {
                R.id.nav_logout -> {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                    showLogoutConfirmationDialog()
                    true
                }
                R.id.nav_help -> {
                    navController.navigate(R.id.nav_help)
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                    true
                }
                else -> {
                    try {
                        if (navController.currentDestination?.id != menuItem.itemId) {
                            navController.navigate(menuItem.itemId)
                        }
                        binding.drawerLayout.closeDrawer(GravityCompat.START)
                        true
                    } catch (e: Exception) {
                        Timber.tag(LogTags.UI).e(e, "Navigation error")
                        false
                    }
                }
            }
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            // ✅ Sticky guard: once we've left intro, mark it as routed
            if (destination.id != R.id.introFragment) {
                introHasRouted = true
            }
            if (destination.id in overlayBlockedDestinations) {
                setHeaderOverlay(false)
            }

            when (destination.id) {
                R.id.schoolOnboardingProvinceFragment,
                R.id.schoolOnboardingSchoolFragment -> {
                    setHeaderOverlay(false)
                }
                R.id.viewPagerFragment,
                R.id.introFragment,
                R.id.itemDetailFragment -> {
                    supportActionBar?.hide()
                    binding.appBarMain.fab.visibility = View.GONE
                    binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                    window.statusBarColor = android.graphics.Color.BLACK
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = 0
                }
                R.id.loginFragment -> {
                    supportActionBar?.hide()
                    setHeaderOverlay(false)
                    binding.appBarMain.fab.visibility = View.GONE
                    binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                    window.statusBarColor = android.graphics.Color.BLACK
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = 0
                }
                R.id.signUpFragment -> {
                    supportActionBar?.show()
                    binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                    binding.appBarMain.fab.visibility = View.GONE
                    binding.appBarMain.toolbar.menu.findItem(R.id.action_search)?.isVisible = false
                }
                R.id.nav_profile,
                R.id.nav_favorites,
                R.id.createItemFragment,
                R.id.editItemFragment,
                R.id.nav_shop,
                R.id.nav_help -> {
                    supportActionBar?.show()
                    binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                    binding.appBarMain.fab.visibility = View.GONE
                    binding.appBarMain.toolbar.menu.findItem(R.id.action_search)?.isVisible = false
                }
                else -> {
                    supportActionBar?.show()
                    binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                    binding.appBarMain.fab.visibility = View.VISIBLE
                    binding.appBarMain.toolbar.menu.findItem(R.id.action_search)?.isVisible = true

                    val nightMode = resources.configuration.uiMode and
                            Configuration.UI_MODE_NIGHT_MASK
                    val isDark = nightMode == Configuration.UI_MODE_NIGHT_YES
                    updateStatusBar()
                    window.statusBarColor = if (isDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = if (isDark) 0 else STATUS_BAR_LIGHT
                }
            }
            applySystemBarsForDestination(destination.id)
        }
    }

    private fun showLogoutConfirmationDialog() {
        DialogHelper.showConfirmationDialog(
            context = this,
            action = DialogAction.Logout,
            onConfirm = {
                performLogout()
            }
        )
    }

    private fun setupPolicyFooter() {
        val navView = binding.navView
        val footerLayout = layoutInflater.inflate(R.layout.nav_footer_policies, navView, false)
        navView.addView(footerLayout, navView.childCount)

        footerLayout.findViewById<TextView>(R.id.tv_privacy)?.setOnClickListener {
            openPolicyUrl("https://skoolswap.co.za/privacy")
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
        footerLayout.findViewById<TextView>(R.id.tv_terms)?.setOnClickListener {
            openPolicyUrl("https://skoolswap.co.za/terms")
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
        footerLayout.findViewById<TextView>(R.id.tv_guidelines)?.setOnClickListener {
            openPolicyUrl("https://skoolswap.co.za/guidelines")
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
        footerLayout.findViewById<TextView>(R.id.tv_prohibited)?.setOnClickListener {
            openPolicyUrl("https://skoolswap.co.za/Prohibited")
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val destinationId = savedInstanceState.getInt("currentDestinationId", R.id.nav_home)
        if (navController.currentDestination?.id != destinationId) {
            navController.navigate(destinationId)
        }
    }

    private fun openPolicyUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            Timber.e(e, "Failed to open URL: $url")
            Toast.makeText(this, "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performLogout() {
        binding.drawerLayout.closeDrawers()

        lifecycleScope.launch {
            try {
                viewModel.logout()
                viewHomeModel.clearHomeData()
                appPreferences.clearUserData()
                workerManager.cancelTokenRefresh()

                val navController = findNavController(R.id.nav_host_fragment_content_main)

                try {
                    navController.navigate(R.id.action_global_logout)
                } catch (e: Exception) {
                    Timber.tag(LogTags.UI).w(e, "Global logout action failed, using fallback")
                    navController.popBackStack(R.id.mobile_navigation, true)
                    navController.navigate(R.id.loginFragment)
                }

                setHeaderOverlay(false)

                Snackbar.make(binding.root, "Logged out successfully", Snackbar.LENGTH_SHORT).show()

            } catch (e: Exception) {
                Timber.tag(LogTags.UI).e(e, "Logout failed")
                Snackbar.make(binding.root, "Logout failed. Please try again.", Snackbar.LENGTH_LONG).show()
            }
        }
    }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            val hits = mutableListOf<View>()
            collectViewsAt(window.decorView, ev.rawX.toInt(), ev.rawY.toInt(), hits)
            hits.forEach {
                val name = try { resources.getResourceEntryName(it.id) } catch (e: Exception) { "no-id" }
                Timber.d("TOUCH_PROBE ${it.javaClass.simpleName} id=$name clickable=${it.isClickable} elev=${it.elevation} vis=${it.visibility}")
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun collectViewsAt(v: View, x: Int, y: Int, out: MutableList<View>) {
        if (v.visibility != View.VISIBLE) return
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        if (x !in loc[0] until loc[0] + v.width || y !in loc[1] until loc[1] + v.height) return
        out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) collectViewsAt(v.getChildAt(i), x, y, out)
    }
    private fun observeAuthState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(AppConstants.TIMEOUT)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.checkAuthState()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)

        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem?.actionView as? androidx.appcompat.widget.SearchView

        searchView?.apply {
            queryHint = "Search..."
            setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String?): Boolean {
                    query?.let { performSearch(it) }
                    return true
                }

                override fun onQueryTextChange(newText: String?): Boolean {
                    if (newText.isNullOrEmpty()) {
                        clearHomeSearch()
                    } else if (newText.length >= MIN_SEARCH_QUERY_LENGTH) {
                        performSearch(newText)
                    }
                    return true
                }
            })

            setOnCloseListener {
                clearHomeSearch()
                true
            }
        }
        return true
    }

    private fun performSearch(query: String) {
        if (query.length < MIN_SEARCH_QUERY_LENGTH) return

        val currentFragment = getCurrentFragment()

        when (currentFragment) {
            is HomeFragment -> currentFragment.performLiveSearch(query)
            is ProductsFragment -> {
                currentFragment.performLiveSearch(query)
            }
            else -> Toast.makeText(this, "Search not available here", Toast.LENGTH_SHORT).show()
        }
    }

    private fun getCurrentFragment(): Fragment? {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment_content_main) as? NavHostFragment
        return navHostFragment?.childFragmentManager?.fragments?.firstOrNull()
    }

    private fun clearHomeSearch() {
        val navHostFragment = supportFragmentManager.findFragmentById(R.id.nav_host_fragment_content_main) as? NavHostFragment
        val currentFragment = navHostFragment?.childFragmentManager?.fragments?.firstOrNull()
        if (currentFragment is HomeFragment) {
            currentFragment.exitSearchMode()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        val currentDestId = navController.currentDestination?.id

        when (currentDestId) {
            R.id.signUpFragment -> {
                navController.navigate(R.id.action_signUpFragment_to_loginFragment)
                return true
            }
            else -> {
                return navController.navigateUp(appBarConfiguration) || super.onSupportNavigateUp()
            }
        }
    }

    private fun updateStatusBar() {
        val nightMode = resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK
        val isDark = nightMode == Configuration.UI_MODE_NIGHT_YES

        window.statusBarColor = if (isDark) {
            android.graphics.Color.BLACK
        } else {
            android.graphics.Color.WHITE
        }

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (isDark) {
            0
        } else {
            STATUS_BAR_LIGHT
        }
    }

    // ============================================================================
    // NAVIGATION OBSERVER — FIXED
    // ============================================================================
    // - Removed the `navigationDestination` observer entirely.
    //   IntroFragment is now the SINGLE source of truth for initial routing.
    // - Kept `forceNavigation` — used for forced logout from checkAuthState().
    // - Added `introHasRouted` sticky guard so a late forceNavigation event
    //   cannot fire after intro has already routed (e.g. on slow networks).
    // ============================================================================
    private fun observeNavigation() {
        viewModel.forceNavigation.observe(this) { destination ->
            // ✅ FIX 1: Ignore nulls immediately to stop the infinite loop
            if (destination == null) return@observe

            val currentDest = navController.currentDestination?.id

            // Old transient guard
            if (currentDest == R.id.introFragment) {
                return@observe
            }

            // Sticky guard
            if (introHasRouted) {
                Timber.tag(LogTags.UI).d(
                    "⏭️ Ignoring forceNavigation($destination) — intro already routed"
                )
                viewModel.clearForceNavigation()
                return@observe
            }

            // Handle actual navigation
            navigateToDestination(destination)
            viewModel.clearForceNavigation()
        }
    }

    // ============================================================================
    // NAVIGATE TO DESTINATION — FIXED
    // ============================================================================
    // - Uses DESTINATION IDs (R.id.nav_home, R.id.viewPagerFragment) instead of
    //   introFragment-scoped ACTION IDs.
    // - Actions like `action_introFragment_to_onboarding` only exist on the
    //   introFragment node. Once we've navigated away, calling them throws
    //   IllegalArgumentException. Destination IDs resolve globally and are safe
    //   from any graph state.
    // - `action_global_logout` is a global action, so it's safe to keep.
    // ============================================================================
    private fun navigateToDestination(destination: NavigationDestination) {
        val currentDestId = navController.currentDestination?.id

        if (currentDestId == R.id.createItemFragment) {
            return
        }

        if (currentDestId == R.id.nav_profile) {
            return
        }

        when (destination) {
            NavigationDestination.HOME -> {
                if (currentDestId == R.id.nav_home) {
                    return
                }
                val popped = navController.popBackStack(R.id.nav_home, false)
                if (!popped) {
                    // ✅ Destination ID, not action_introFragment_to_nav_home
                    navController.navigate(R.id.nav_home)
                }
            }
            NavigationDestination.LOGIN -> {
                if (currentDestId == R.id.loginFragment) {
                    return
                }
                // action_global_logout is a global action — safe from anywhere
                navController.navigate(R.id.action_global_logout)
            }
            NavigationDestination.ONBOARDING -> {
                if (currentDestId == R.id.viewPagerFragment) {
                    return
                }
                val popped = navController.popBackStack(R.id.viewPagerFragment, false)
                if (!popped) {
                    // ✅ Destination ID, not action_introFragment_to_onboarding
                    navController.navigate(R.id.viewPagerFragment)
                }
            }
            else -> {
                navController.navigate(R.id.action_global_logout)
            }
        }
    }

    private fun applySystemBarsForDestination(destinationId: Int? = navController.currentDestination?.id) {
        val window = window
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isDark = nightMode == Configuration.UI_MODE_NIGHT_YES

        val isIntroLike = destinationId == R.id.introFragment ||
                destinationId == R.id.loginFragment ||
                destinationId == R.id.viewPagerFragment ||
                destinationId == R.id.schoolOnboardingProvinceFragment ||
                destinationId == R.id.schoolOnboardingSchoolFragment ||
                destinationId == R.id.itemDetailFragment
        WindowCompat.setDecorFitsSystemWindows(window, true)

        if (isIntroLike) {
            window.statusBarColor = android.graphics.Color.BLACK
            window.navigationBarColor = android.graphics.Color.BLACK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        } else {
            window.statusBarColor = if (isDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            window.navigationBarColor = if (isDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    private fun refreshToolbarVisibility() {
        val currentDestination = navController.currentDestination?.id
        Timber.tag(LogTags.UI).d("🔄 Refreshing toolbar for destination: $currentDestination")

        when (currentDestination) {
            R.id.schoolOnboardingProvinceFragment,
            R.id.schoolOnboardingSchoolFragment,
            R.id.viewPagerFragment,
            R.id.introFragment,
            R.id.itemDetailFragment -> {
                supportActionBar?.hide()
                binding.appBarMain.fab.visibility = View.GONE
            }
            R.id.loginFragment -> {
                supportActionBar?.hide()
                binding.appBarMain.fab.visibility = View.GONE
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                // Safety: kill any residual translation
                binding.drawerLayout.getChildAt(0)?.translationX = 0f
                window.statusBarColor = android.graphics.Color.BLACK
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = 0
            }
            else -> {
                supportActionBar?.show()
                binding.appBarMain.fab.visibility = View.VISIBLE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Timber.tag(LogTags.UI).d("🔄 onResume called")

        if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
            binding.drawerLayout.closeDrawers()
        }

        val currentId = navController.currentDestination?.id
        val isAuthScreen = currentId == R.id.loginFragment ||
                currentId == R.id.signUpFragment ||
                currentId == R.id.forgotPasswordFragment ||
                currentId == R.id.introFragment ||
                currentId == R.id.viewPagerFragment ||
                currentId == R.id.schoolOnboardingProvinceFragment ||
                currentId == R.id.schoolOnboardingSchoolFragment

        if (isAuthScreen) {
            setHeaderOverlay(false)
            binding.loadingOverlay.apply {
                animate().cancel()
                alpha = 0f
                visibility = View.GONE
                isClickable = false
                isFocusable = false
            }
        }

        if (viewModel.suppressNextResumeRefresh) {
            viewModel.suppressNextResumeRefresh = false
            Timber.tag(LogTags.UI).d("⏭️ Skipping toolbar refresh - returning from camera/gallery")
            applySystemBarsForDestination()
            refreshToolbarVisibility()
            return
        }

        applySystemBarsForDestination()
        refreshToolbarVisibility()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarsForDestination()
    }

    override fun onPause() {
        super.onPause()
        Timber.tag(LogTags.UI).d("🔥 onPause at ${System.currentTimeMillis()}")
    }
}