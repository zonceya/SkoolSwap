package za.co.skoolswap.ui.login

import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import za.co.skoolswap.R
import za.co.skoolswap.common.constants.AppConstants
import za.co.skoolswap.common.constants.AppConstants.LogTags
import za.co.skoolswap.common.constants.ErrorConstants
import za.co.skoolswap.databinding.FragmentLoginBinding
import za.co.skoolswap.data.local.datastore.AppPreferences
import za.co.skoolswap.domain.repository.AuthRepositoryInterface
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class LoginFragment : Fragment() {

    private var _binding: FragmentLoginBinding? = null
    private val binding get() = _binding!!
    private val viewModel: LoginViewModel by viewModels()

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var authRepository: AuthRepositoryInterface

    private var isSigningIn = false
    private var isGoogleSignIn = false
    private var imeLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    companion object {
        private const val GOOGLE_SIGN_IN_TIMEOUT_MS = 15000L
        private const val EMAIL_SIGN_IN_TIMEOUT_MS = 10000L
        private const val NAVIGATION_DELAY_MS = 600L
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val fromIntro = arguments?.getBoolean("from_intro", false) ?: false
        if (!fromIntro) {
            checkExistingSession()
        }

        setupUI()
        setupImeHandling()
        observeViewModel()
        isSigningIn = false
        isGoogleSignIn = false
        binding.signInButton.isEnabled = true
        binding.loginButton.isEnabled = true
        showLoadingOverlay(false)               // local overlay
        binding.progressBar.visibility = View.GONE
    }

    private fun setupUI() {
        if (_binding == null) return

        setBoxStrokeColor(binding.emailLayout, ContextCompat.getColor(requireContext(), R.color.white))
        setBoxStrokeColor(binding.passwordLayout, ContextCompat.getColor(requireContext(), R.color.white))

        // Google Sign-In
        binding.signInButton.setOnClickListener {
            if (isSigningIn) return@setOnClickListener

            isSigningIn = true
            isGoogleSignIn = true
            binding.signInButton.isEnabled = false

            showLoadingOverlay(true, "Signing in with Google...")

            viewModel.signInWithGoogle(requireActivity())

            binding.signInButton.postDelayed({
                if (isSigningIn) {
                    isSigningIn = false
                    isGoogleSignIn = false
                    if (_binding != null) {
                        binding.signInButton.isEnabled = true
                    }
                }
            }, GOOGLE_SIGN_IN_TIMEOUT_MS)
        }

        // Email/Password Login
        binding.loginButton.setOnClickListener {
            if (isSigningIn) return@setOnClickListener

            val email = binding.emailInput.text.toString().trim()
            val password = binding.passwordInput.text.toString()

            if (email.isEmpty()) {
                binding.emailLayout.error = "Email is required"
                return@setOnClickListener
            }

            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                binding.emailLayout.error = "Invalid email format"
                return@setOnClickListener
            }

            if (password.isEmpty()) {
                binding.passwordLayout.error = "Password is required"
                return@setOnClickListener
            }

            binding.emailLayout.error = null
            binding.passwordLayout.error = null

            isSigningIn = true
            binding.loginButton.isEnabled = false

            showLoadingOverlay(true, "Signing in...")

            viewModel.signInWithEmail(email, password)

            binding.loginButton.postDelayed({
                if (isSigningIn) {
                    isSigningIn = false
                    if (_binding != null) {
                        binding.loginButton.isEnabled = true
                    }
                }
            }, EMAIL_SIGN_IN_TIMEOUT_MS)
        }

        binding.textForgotPassword?.setOnClickListener {
            findNavController().navigate(R.id.action_loginFragment_to_forgotPasswordFragment)
        }

        binding.textSignUpLink.setOnClickListener {
            if (_binding != null) {
                findNavController().navigate(R.id.action_loginFragment_to_signUpFragment)
            }
        }
    }
    private fun setupImeHandling() {
        val scroll = binding.loginScroll
        val basePadding = scroll.paddingBottom
        val visibleFrame = Rect()
        val location = IntArray(2)

        // Pad the scroll view by however much of it the keyboard covers.
        // Covers 0px when the window resizes; covers the full keyboard when edge-to-edge.
        imeLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            val b = _binding ?: return@OnGlobalLayoutListener
            b.loginScroll.getWindowVisibleDisplayFrame(visibleFrame)
            b.loginScroll.getLocationOnScreen(location)
            val scrollBottom = location[1] + b.loginScroll.height
            val covered = (scrollBottom - visibleFrame.bottom).coerceAtLeast(0)
            val wanted = basePadding + covered

            if (b.loginScroll.paddingBottom != wanted) {
                b.loginScroll.updatePadding(bottom = wanted)
                when {
                    b.emailInput.hasFocus() -> scrollToView(b.emailLayout)
                    b.passwordInput.hasFocus() -> scrollToView(b.passwordLayout)
                }
            }
        }
        scroll.viewTreeObserver.addOnGlobalLayoutListener(imeLayoutListener)

        binding.emailInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) scrollToView(binding.emailLayout)
        }
        binding.passwordInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) scrollToView(binding.passwordLayout)
        }
    }

    private fun showLoadingOverlay(show: Boolean, message: String? = null) {
        if (_binding == null) return
        val overlay = binding.loadingOverlay

        message?.let {
            overlay.findViewById<TextView>(R.id.loadingMessage)?.text = it
        }

        if (show) {
            overlay.bringToFront()
            overlay.visibility = View.VISIBLE
            overlay.alpha = 0f
            // ✅ setListener(null) clears the stale listener
            overlay.animate().setListener(null).alpha(1f).setDuration(300).start()
        } else {
            // ✅ withEndAction instead of setListener
            overlay.animate().setListener(null).alpha(0f).setDuration(300)
                .withEndAction { overlay.visibility = View.GONE }.start()
        }
    }

    private fun setBoxStrokeColor(textInputLayout: TextInputLayout, color: Int) {
        try {
            val states = arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_hovered),
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf()
            )
            val colors = intArrayOf(color, color, color, color)
            val colorStateList = ColorStateList(states, colors)

            textInputLayout.setBoxStrokeColorStateList(colorStateList)
            textInputLayout.hintTextColor = colorStateList
            textInputLayout.defaultHintTextColor = colorStateList
        } catch (e: Exception) {
            Timber.tag(LogTags.UI).e(e, "Error setting box stroke color")
        }
    }
    private fun scrollToView(target: View) {
        val scroll = _binding?.loginScroll ?: return
        scroll.postDelayed({
            if (_binding == null) return@postDelayed
            val rect = Rect()
            target.getDrawingRect(rect)
            scroll.offsetDescendantRectToMyCoords(target, rect)
            scroll.smoothScrollTo(0, (rect.top - 96).coerceAtLeast(0))
        }, 150)
    }
    private fun observeViewModel() {
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            if (_binding == null) return@observe

            if (!isGoogleSignIn) {
                if (isLoading) {
                    binding.loginButton.isEnabled = false
                } else {
                    binding.loginButton.isEnabled = !isSigningIn
                }
            }
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            if (error != null && _binding != null) {
                showLoadingOverlay(false)
                binding.progressBar.visibility = View.GONE

                val userMessage = when {
                    error.contains("530") -> ErrorConstants.Messages.UserFriendly.SESSION_EXPIRED
                    error.contains("500") || error.contains("503") -> ErrorConstants.Messages.UserFriendly.SERVER_DOWN
                    error.contains("timeout") || error.contains("timed out") -> ErrorConstants.Messages.UserFriendly.TIMEOUT
                    error.contains("network") || error.contains("internet") -> ErrorConstants.Messages.UserFriendly.NO_INTERNET
                    else -> error
                }

                Snackbar.make(
                    binding.root,
                    userMessage,
                    Snackbar.LENGTH_LONG
                ).show()

                isSigningIn = false
                isGoogleSignIn = false
                binding.signInButton.isEnabled = true
                binding.loginButton.isEnabled = true
            }
        }

        viewModel.loginSuccess.observe(viewLifecycleOwner) { user ->
            if (user != null && _binding != null) {
                showLoadingOverlay(false)

                binding.loadingOverlay.postDelayed({
                    navigateAfterLogin(user)
                }, NAVIGATION_DELAY_MS)
            }
        }
    }

    private fun checkExistingSession() {
        binding.root.visibility = View.VISIBLE
    }

    private fun navigateAfterLogin(user: za.co.skoolswap.domain.model.User) {
        if (!isAdded || isDetached) return
        try {
            if (user.schoolMapped) {
                val bundle = Bundle().apply {
                    user.schoolId?.let { putInt(AppConstants.ARG_SCHOOL_ID, it) }
                }
                findNavController().navigate(R.id.action_loginFragment_to_nav_home, bundle)
            } else {
                // ✅ Navigate to Province Selection first
                findNavController().navigate(R.id.action_loginFragment_to_schoolOnboardingProvinceFragment)
            }
        } catch (e: Exception) {
            Timber.tag(LogTags.UI).e(e, "Navigation failed")
        }
    }

    override fun onDestroyView() {
        _binding?.loginScroll?.viewTreeObserver?.let { vto ->
            if (vto.isAlive) imeLayoutListener?.let { vto.removeOnGlobalLayoutListener(it) }
        }
        imeLayoutListener = null
        showLoadingOverlay(false)
        super.onDestroyView()
        _binding = null
    }
}