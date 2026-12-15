package com.joy.notepad

import android.app.Activity
import android.app.AlertDialog
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.Toast

object SecurityHelper {

    fun canUseBiometric(act: Activity): Boolean {
        return try {
            val bm = act.getSystemService(BiometricManager::class.java)
            bm?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    fun authenticate(act: Activity, title: String, onSuccess: () -> Unit) {
        if (!NoteStore.hasPin(act)) {
            onSuccess()
            return
        }
        if (NoteStore.isBioEnabled(act) && canUseBiometric(act)) {
            try {
                val cancel = CancellationSignal()
                val prompt = BiometricPrompt.Builder(act)
                    .setTitle(title)
                    .setSubtitle("ফিঙ্গারপ্রিন্ট দিন অথবা পিন ব্যবহার করুন")
                    .setNegativeButton("পিন দিন", act.mainExecutor) { _, _ ->
                        askPinDialog(act, title, onSuccess)
                    }
                    .build()
                prompt.authenticate(cancel, act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        act.runOnUiThread { onSuccess() }
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        act.runOnUiThread {
                            if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED &&
                                errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                            ) {
                                askPinDialog(act, title, onSuccess)
                            }
                        }
                    }
                })
                return
            } catch (_: Exception) {}
        }
        askPinDialog(act, title, onSuccess)
    }

    fun askPinDialog(act: Activity, title: String, onSuccess: () -> Unit) {
        val et = EditText(act).apply {
            hint = "৪ সংখ্যার পিন"
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(act)
            .setTitle(title)
            .setView(et)
            .setPositiveButton("খুলুন") { _, _ ->
                if (NoteStore.verifyPin(act, et.text.toString().trim())) {
                    onSuccess()
                } else {
                    Toast.makeText(act, "ভুল পিন!", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    fun askSetPin(act: Activity, onSaved: () -> Unit) {
        val et = EditText(act).apply {
            hint = "নতুন ৪-৬ সংখ্যার পিন"
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(act)
            .setTitle("নতুন পিন সেট করুন")
            .setView(et)
            .setPositiveButton("সেভ") { _, _ ->
                val p = et.text.toString().trim()
                if (p.length >= 4) {
                    NoteStore.setPin(act, p)
                    Toast.makeText(act, "পিন সেভ হয়েছে", Toast.LENGTH_SHORT).show()
                    onSaved()
                } else {
                    Toast.makeText(act, "কমপক্ষে ৪ সংখ্যার পিন দিন", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }
}
