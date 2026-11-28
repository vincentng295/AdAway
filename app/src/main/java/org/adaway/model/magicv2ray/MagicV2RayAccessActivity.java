package org.adaway.model.magicv2ray;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Invisible trampoline: Magic V2Ray only learns who asks to read its nodes through
 * {@code startActivityForResult}, which needs an Activity. {@link MagicV2RayModel} starts this one and waits
 * for the answer.
 */
public class MagicV2RayAccessActivity extends Activity {
    private static final int REQUEST_CODE = 42;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) return;          // recreated: the result is still coming
        if (!MagicV2Ray.requestNodeAccess(this, REQUEST_CODE)) {
            MagicV2RayModel.deliverAccessResult(false);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CODE) return;
        boolean granted = resultCode == RESULT_OK && (data == null || data.getBooleanExtra("granted", true));
        MagicV2RayModel.deliverAccessResult(granted);
        finish();
    }
}
