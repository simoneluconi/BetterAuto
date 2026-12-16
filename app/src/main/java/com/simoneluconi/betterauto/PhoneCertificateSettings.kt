package com.simoneluconi.betterauto

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.aap.IdentityException
import com.simoneluconi.betterauto.aap.PhoneIdentity
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/**
 * The phone's certificate, in the phone's settings: which one the car is shown and where it comes from, importing
 * one's own (a key and its certificate, picked from files on the phone) and going back to the app's own.
 */
@Composable
fun PhoneCertificateSettings() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<PhoneIdentity.Info?>(null) }
    var loaded by remember { mutableStateOf(false) }
    // What the last import or removal said
    var result by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var reloads by remember { mutableIntStateOf(0) }
    LaunchedEffect(reloads) {
        info = withContext(Dispatchers.Default) { PhoneIdentity.info(context) }
        loaded = true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            result = withContext(Dispatchers.IO) { importFiles(context, uris) }
            confirmRemove = false
            reloads++
        }
    }

    val current = info
    when {
        !loaded -> Unit
        current == null -> CarLabel(stringResource(R.string.certificate_none), 15.sp, WarningAmber, weight = FontWeight.Bold, maxLines = 3)
        current.development -> CarLabel(stringResource(R.string.certificate_dev), 15.sp, colors.text, maxLines = 5, lineHeight = 20.sp)
        else -> {
            CarLabel(
                stringResource(R.string.certificate_in_use, current.subject ?: stringResource(R.string.certificate_unknown)),
                15.sp, colors.text, weight = FontWeight.Bold, maxLines = 2,
            )
            Column {
                CertificateRow(stringResource(R.string.certificate_issuer), current.issuer ?: stringResource(R.string.certificate_unknown))
                Line()
                CertificateRow(stringResource(R.string.certificate_valid_until), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(current.notAfter)))
                Line()
                CertificateRow(
                    stringResource(R.string.certificate_origin),
                    stringResource(
                        when (current.source) {
                            PhoneIdentity.Source.IMPORTED -> R.string.certificate_origin_imported
                            PhoneIdentity.Source.KEPT -> R.string.certificate_origin_kept
                            PhoneIdentity.Source.APK -> R.string.certificate_origin_apk
                        }
                    ),
                )
            }
            val now = System.currentTimeMillis()
            when {
                current.notAfter < now -> Warning(stringResource(R.string.certificate_expired))
                current.notAfter - now < EXPIRING_MS -> Warning(stringResource(R.string.certificate_expiring))
            }
            if (current.selfSigned) Warning(stringResource(R.string.certificate_self_signed))
        }
    }
    result?.let { CarLabel(it, 14.sp, colors.focus, weight = FontWeight.Bold, maxLines = 4) }
    CarLabel(stringResource(R.string.certificate_hint), 14.sp, colors.text2, maxLines = 4, lineHeight = 19.sp)
    PillButton(stringResource(R.string.certificate_import), primary = true) {
        result = null
        picker.launch(arrayOf("*/*"))
    }
    // No dead end: back to the app's own certificate
    if (current != null && current.source != PhoneIdentity.Source.APK) {
        PillButton(stringResource(if (confirmRemove) R.string.certificate_remove_confirm else R.string.certificate_remove), primary = false) {
            if (!confirmRemove) {
                confirmRemove = true
                return@PillButton
            }
            confirmRemove = false
            scope.launch {
                withContext(Dispatchers.Default) { PhoneIdentity.remove(context) }
                result = context.getString(R.string.certificate_removed)
                reloads++
            }
        }
    }
}

/** Reads the picked files and imports them; what to tell the user. */
private fun importFiles(context: Context, uris: List<Uri>): String = try {
    val files = uris.map { uri -> readSmall(context, uri) ?: return context.getString(R.string.certificate_error_too_big) }
    PhoneIdentity.import(context, files)
    context.getString(R.string.certificate_imported)
} catch (e: IdentityException) {
    EventLog.log("Phone certificate: not imported, ${e.message}")
    context.getString(
        when (e.problem) {
            IdentityException.Problem.OLD_FORMAT -> R.string.certificate_error_old_format
            IdentityException.Problem.ENCRYPTED -> R.string.certificate_error_encrypted
            IdentityException.Problem.NO_KEY -> R.string.certificate_error_no_key
            IdentityException.Problem.NO_CERTIFICATE -> R.string.certificate_error_no_certificate
            IdentityException.Problem.NO_MATCH -> R.string.certificate_error_no_match
            IdentityException.Problem.SEVERAL -> R.string.certificate_error_several
            IdentityException.Problem.PKCS12 -> R.string.certificate_error_pkcs12
        }
    )
} catch (e: Exception) {
    EventLog.log("Phone certificate: not imported, ${e.message ?: e}")
    context.getString(R.string.certificate_error_read)
}

/** A picked file's bytes; null when it is too big to be a certificate or a key. */
private fun readSmall(context: Context, uri: Uri): ByteArray? {
    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("can't open the picked file")
    return input.use {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > PhoneIdentity.MAX_FILE_BYTES) return null
        }
        out.toByteArray()
    }
}

@Composable
private fun CertificateRow(label: String, value: String) {
    val colors = LocalCarColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CarLabel(label, 15.sp, colors.text2, Modifier.weight(1f))
        CarLabel(value, 15.sp, colors.text, Modifier.weight(1.4f), weight = FontWeight.Bold, maxLines = 2)
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(LocalCarColors.current.line))

@Composable
private fun Warning(text: String) = CarLabel(text, 14.sp, WarningAmber, weight = FontWeight.Bold, maxLines = 3)

/** A certificate this close to its end is said to expire soon. */
private const val EXPIRING_MS = 30L * 24 * 60 * 60 * 1000
