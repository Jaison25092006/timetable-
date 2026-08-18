package com.classbell.share

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.classbell.MainActivity

/**
 * Opens WhatsApp / the SMS composer / the system chooser with a message
 * pre-filled. **Nothing is ever sent automatically** — every path lands the user
 * in another app with the text typed out, and they press send themselves.
 *
 * That is the only thing WhatsApp permits, and it is also why this feature needs
 * no permissions at all: no SEND_SMS, no READ_CONTACTS, no INTERNET.
 */
object MessageLaunchers {

    private const val TAG = "ClassBell/Share"

    private const val WHATSAPP = "com.whatsapp"
    private const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    /** What actually happened, so the UI can be honest about it. */
    enum class Result {
        /** Opened the app we aimed for. */
        OPENED,

        /** That app was missing; the system chooser was opened instead. */
        FELL_BACK_TO_CHOOSER,

        /** Nothing on the device could handle it. */
        FAILED
    }

    /* ------------------------------------------------------------------ */
    /*  WhatsApp                                                          */
    /* ------------------------------------------------------------------ */

    /**
     * Opens WhatsApp with [message] pre-typed.
     *
     * @param phone already normalised digits (see [PhoneNumbers.normalize]), or
     *   null to let the user choose the recipient inside WhatsApp — which is the
     *   more reliable path, since it needs no stored numbers and never hits the
     *   "this number is not on WhatsApp" dead end.
     */
    fun whatsApp(context: Context, message: String, phone: String? = null): Result {
        // Uri.encode percent-encodes spaces as %20 and newlines as %0A. Do NOT use
        // URLEncoder here: it emits "+" for spaces, which wa.me shows literally.
        val encoded = Uri.encode(message)
        val target = phone?.takeIf { it.isNotBlank() }.orEmpty()
        val uri = Uri.parse("https://wa.me/$target?text=$encoded")

        // WhatsApp, then WhatsApp Business — and nothing else.
        //
        // Deliberately NOT falling back to "any app that handles https": a
        // browser will happily take a wa.me link and then dead-end on a
        // "download WhatsApp" page. If neither WhatsApp is installed, the share
        // chooser is the genuinely useful answer, and it still lists WhatsApp if
        // the user has it under some other package (a dual-app clone, say).
        for (pkg in listOf(WHATSAPP, WHATSAPP_BUSINESS)) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage(pkg)
            }
            if (tryStart(context, intent)) return Result.OPENED
        }

        Log.i(TAG, "WhatsApp not available, falling back to the chooser")
        return if (generic(context, message) == Result.OPENED) {
            Result.FELL_BACK_TO_CHOOSER
        } else {
            Result.FAILED
        }
    }

    /* ------------------------------------------------------------------ */
    /*  SMS                                                               */
    /* ------------------------------------------------------------------ */

    /**
     * Opens the default Messages app with the body pre-filled. With no [phone],
     * the composer opens empty-to and the user picks the recipient there.
     *
     * ACTION_SENDTO + "smsto:" only ever *opens* the composer, so this needs no
     * SEND_SMS permission.
     */
    fun sms(context: Context, message: String, phone: String? = null): Result {
        val target = phone?.takeIf { it.isNotBlank() }.orEmpty()
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$target")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // "sms_body" is the extra every Android SMS app honours.
            putExtra("sms_body", message)
            putExtra(Intent.EXTRA_TEXT, message)
        }

        if (tryStart(context, intent)) return Result.OPENED

        Log.i(TAG, "No SMS app, falling back to the chooser")
        return if (generic(context, message) == Result.OPENED) {
            Result.FELL_BACK_TO_CHOOSER
        } else {
            Result.FAILED
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Anything else                                                     */
    /* ------------------------------------------------------------------ */

    /** The system share sheet — Telegram, email, clipboard, notes, whatever. */
    fun generic(context: Context, message: String, subject: String? = null): Result {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        val chooser = Intent.createChooser(send, "Share class").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // MainActivity accepts ACTION_SEND text/plain so friends can send us
            // a timetable code. That makes ClassBell show up in its own share
            // sheet, where picking it would just fail to parse a class message —
            // so hide ourselves.
            putExtra(
                Intent.EXTRA_EXCLUDE_COMPONENTS,
                arrayOf(ComponentName(context, MainActivity::class.java))
            )
        }

        return if (tryStart(context, chooser)) Result.OPENED else Result.FAILED
    }

    /* ------------------------------------------------------------------ */

    /**
     * `startActivity` throws when nothing can handle the intent — including when
     * package visibility hides the target on API 30+, which is why the manifest
     * declares `<queries>` for WhatsApp, `smsto:` and `https:`.
     */
    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.d(TAG, "No handler for ${intent.`package` ?: intent.data}", e)
        false
    } catch (e: SecurityException) {
        // Some OEM SMS apps guard their composer oddly.
        Log.w(TAG, "Refused to open ${intent.`package` ?: intent.data}", e)
        false
    }
}
