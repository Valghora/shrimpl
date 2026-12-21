package com.valghora.shrimpl.update

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.container

/**
 * The update notification's Update action (docs/SHRIMPL_SPEC.md R14.5): starts installing the release
 * Shrimpl last found and opens Settings. It shows nothing and isn't exported, so only Shrimpl's own
 * notification can start an update.
 */
class UpdateActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container.updates?.let { updates ->
            (updates.status.value.result as? UpdateResult.Available)?.let { updates.install(it.release) }
        }
        startActivity(
            Intent(this, ShrimplActivity::class.java)
                .setAction(ShrimplActivity.ACTION_SHOW_UPDATES)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        // Theme.NoDisplay requires finishing before onResume.
        finish()
    }
}
