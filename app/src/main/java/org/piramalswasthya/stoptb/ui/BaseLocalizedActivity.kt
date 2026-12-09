package org.piramalswasthya.stoptb.ui

import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.MyContextWrapper
import org.piramalswasthya.stoptb.helpers.TapjackingProtectionHelper

/**
 * Base for the app's activities: applies the selected app language, and for screens with
 * [tapjackingProtected] the tapjacking protection.
 *
 * Tapjacking protection, as each protected screen did it before:
 *  - window security (screenshot block in prod) before the activity's own onCreate work;
 *  - taps through a screen overlay are dropped ([dispatchTouchEvent]).
 * The screen still calls TapjackingProtectionHelper.enableTouchFiltering after its
 * setContentView, as before, because it needs the content view.
 */
abstract class BaseLocalizedActivity : AppCompatActivity() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface LanguageEntryPoint {
        val preferenceDao: PreferenceDao
    }

    /** True for screens that block taps through screen overlays. */
    protected open val tapjackingProtected: Boolean
        get() = false

    override fun attachBaseContext(newBase: Context) {
        val pref = EntryPointAccessors.fromApplication(
            newBase, LanguageEntryPoint::class.java
        ).preferenceDao
        super.attachBaseContext(
            MyContextWrapper.wrap(
                newBase,
                newBase.applicationContext,
                pref.getCurrentLanguage().symbol
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (tapjackingProtected) TapjackingProtectionHelper.applyWindowSecurity(this)
        super.onCreate(savedInstanceState)
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        return if (!tapjackingProtected || TapjackingProtectionHelper.isTouchAllowed(this, ev)) {
            super.dispatchTouchEvent(ev)
        } else {
            false
        }
    }
}
