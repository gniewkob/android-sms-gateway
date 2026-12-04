package me.capcom.smsgateway.ui

import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.capcom.smsgateway.R
import me.capcom.smsgateway.domain.EntitySource
import me.capcom.smsgateway.domain.ProcessingState
import me.capcom.smsgateway.modules.connection.ConnectionService
import me.capcom.smsgateway.modules.gateway.GatewayService
import me.capcom.smsgateway.modules.gateway.GatewaySettings
import me.capcom.smsgateway.modules.messages.MessagesService
import me.capcom.smsgateway.modules.messages.MessagesSettings
import org.koin.android.ext.android.inject

/** Local setup and inspection only. No registration, network probe, start or resume action. */
class ApplianceHomeFragment : Fragment() {
    private val gateway: GatewaySettings by inject()
    private val gatewayService: GatewayService by inject()
    private val messages: MessagesService by inject()
    private val messageSettings: MessagesSettings by inject()
    private val connection: ConnectionService by inject()

    private var workerActive: Boolean? = null
    private var networkAvailable: Boolean? = null
    private var busy = false

    private data class Snapshot(
        val stopped: Boolean?,
        val enabled: Boolean?,
        val credentials: ApplianceUiPolicy.Credentials,
        val counts: List<Int>?
    )

    private fun snapshot(): Snapshot {
        val stopped = runCatching { messageSettings.emergencyStop }.getOrNull()
        val enabled = runCatching { gateway.enabled }.getOrNull()
        val credentials = ApplianceUiPolicy.credentials(
            { gateway.privateToken }, { gateway.registrationInfo != null }
        )
        val counts = runCatching {
            listOf(ProcessingState.Pending, ProcessingState.Dispatching, ProcessingState.Unknown).map {
                messages.countMessages(EntitySource.Cloud, it, 0L, System.currentTimeMillis())
            }
        }.getOrNull()
        return Snapshot(stopped, enabled, credentials, counts)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val context = requireContext()
        val padding = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        fun label(value: CharSequence) = TextView(context).also {
            it.text = value
            it.setPadding(0, padding / 2, 0, padding / 2)
            root.addView(it)
        }
        label(getString(R.string.appliance_title)).textSize = 24f
        label(gateway.serverUrl)
        val network = label("")
        val worker = label("")
        label(getString(R.string.appliance_backend_unverified))
        val credentialState = label("")
        val queue = label("")
        val stopState = label("")
        val stop = Button(context).apply {
            setText(R.string.appliance_stop)
            isEnabled = true
            root.addView(this)
        }
        val token = EditText(context).apply {
            setHint(R.string.appliance_token_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSaveEnabled = false
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(512))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            isEnabled = false
            root.addView(this)
        }
        val save = Button(context).apply {
            setText(R.string.appliance_save)
            isEnabled = false
            root.addView(this)
        }
        val feedback = label(getString(R.string.appliance_setup_only))

        // The views and listeners belong to this fragment view's lifecycle.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewDetachedFromWindow(v: View) { token.text?.clear() }
            override fun onViewAttachedToWindow(v: View) = Unit
        })
        viewSetup = { owner ->
            fun render(s: Snapshot) {
                network.setText(when (networkAvailable) {
                    true -> R.string.appliance_network_available
                    false -> R.string.appliance_network_unavailable
                    null -> R.string.appliance_network_unknown
                })
                worker.setText(when (workerActive) {
                    true -> R.string.appliance_worker_scheduled
                    false -> R.string.appliance_worker_idle
                    null -> R.string.appliance_worker_unknown
                })
                credentialState.setText(when (s.credentials) {
                    ApplianceUiPolicy.Credentials.Missing -> R.string.appliance_credentials_missing
                    ApplianceUiPolicy.Credentials.Stored -> R.string.appliance_credentials_stored
                    ApplianceUiPolicy.Credentials.Registered -> R.string.appliance_credentials_registered
                    ApplianceUiPolicy.Credentials.Unavailable -> R.string.appliance_credentials_unavailable
                })
                queue.text = s.counts?.let {
                    getString(R.string.appliance_queue_counts, it[0], it[1], it[2])
                } ?: getString(R.string.appliance_queue_unknown)
                stopState.setText(when (s.stopped) {
                    true -> R.string.appliance_stop_set
                    false -> R.string.appliance_stop_not_set
                    null -> R.string.appliance_stop_unknown
                })
                val edit = !busy && s.stopped == true && s.enabled == false &&
                    ApplianceUiPolicy.mayEditCredentials(true, false, workerActive, s.credentials)
                token.isEnabled = edit
                save.isEnabled = edit
                if (!edit) token.text?.clear()
                stop.isEnabled = !busy
            }
            var last: Snapshot? = null
            gatewayService.isActiveLiveData(context).observe(owner) {
                workerActive = it
                last?.let(::render)
            }
            connection.status.observe(owner) {
                networkAvailable = it
                last?.let(::render)
            }
            owner.lifecycleScope.launch {
                while (true) {
                    if (!busy) {
                        val current = withContext(Dispatchers.IO) { snapshot() }
                        if (!busy) {
                            last = current
                            render(current)
                        }
                    }
                    delay(2000)
                }
            }
            stop.setOnClickListener {
                if (busy) return@setOnClickListener
                busy = true
                last?.let(::render)
                owner.lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            messageSettings.import(mapOf("emergency_stop" to true))
                            check(messageSettings.emergencyStop)
                        }.isSuccess
                    }
                    feedback.setText(if (ok) R.string.appliance_stop_set else R.string.appliance_stop_failed)
                    busy = false
                    val current = withContext(Dispatchers.IO) { snapshot() }
                    last = current
                    render(current)
                }
            }
            save.setOnClickListener {
                if (busy) return@setOnClickListener
                val value = token.text.toString()
                token.text?.clear()
                if (!ApplianceUiPolicy.validToken(value)) {
                    feedback.setText(R.string.appliance_token_invalid)
                    return@setOnClickListener
                }
                busy = true
                last?.let(::render)
                owner.lifecycleScope.launch {
                    val active = workerActive
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            check(ApplianceUiPolicy.mayEditCredentials(
                                messageSettings.emergencyStop, gateway.enabled, active,
                                ApplianceUiPolicy.credentials(
                                    { gateway.privateToken }, { gateway.registrationInfo != null }
                                )
                            ))
                            gateway.import(mapOf("private_token" to value))
                            check(gateway.privateToken == value)
                        }.isSuccess
                    }
                    feedback.setText(if (ok) R.string.appliance_token_saved else R.string.appliance_token_failed)
                    busy = false
                    val current = withContext(Dispatchers.IO) { snapshot() }
                    last = current
                    render(current)
                }
            }
        }
        return ScrollView(context).apply { addView(root) }
    }

    private var viewSetup: ((androidx.lifecycle.LifecycleOwner) -> Unit)? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        busy = false
        workerActive = null
        networkAvailable = null
        viewSetup?.invoke(viewLifecycleOwner)
        viewSetup = null
    }

    override fun onDestroyView() {
        viewSetup = null
        super.onDestroyView()
    }
}
