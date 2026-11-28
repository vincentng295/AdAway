package org.adaway.ui.prefs;

import static android.widget.Toast.LENGTH_SHORT;
import static org.adaway.ui.prefs.PrefsActivity.PREFERENCE_NOT_FOUND;
import static org.adaway.util.Constants.PREFS_NAME;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.google.common.net.InetAddresses;

import org.adaway.R;
import org.adaway.helper.PreferenceHelper;
import org.adaway.model.magicv2ray.MagicV2Ray;
import org.adaway.util.AppExecutors;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * This fragment is the preferences fragment for the Magic V2Ray ad blocker.
 */
public class PrefsMagicV2RayFragment extends PreferenceFragmentCompat {
    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        getPreferenceManager().setSharedPreferencesName(PREFS_NAME);
        addPreferencesFromResource(R.xml.preferences_magicv2ray);
        bindRedirection();
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        PrefsActivity.setAppBarTitle(this, R.string.pref_magicv2ray_title);
    }

    @Override
    public void onResume() {
        super.onResume();
        updateInfo();
    }

    private void updateInfo() {
        Preference info = findPreference(getString(R.string.pref_magicv2ray_info_key));
        assert info != null : PREFERENCE_NOT_FOUND;
        Context appContext = requireContext().getApplicationContext();
        AppExecutors executors = AppExecutors.getInstance();
        executors.diskIO().execute(() -> {
            MagicV2Ray.Info magic = MagicV2Ray.info(appContext);
            String summary = magic.summary();
            executors.mainThread().execute(() -> {
                if (!isAdded()) return;
                if (magic.isSupported()) {
                    info.setSummary(summary);
                    info.setSelectable(false);
                    info.setIntent(null);
                } else {
                    // Not installed or too old: tapping opens the download page
                    info.setSummary(summary + "\n" + getString(R.string.pref_magicv2ray_update, MagicV2Ray.UPDATE_URL));
                    info.setSelectable(true);
                    info.setIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(MagicV2Ray.UPDATE_URL)));
                }
            });
        });
    }

    private void bindRedirection() {
        boolean ipv6Enabled = PreferenceHelper.getEnableIpv6(requireContext());
        Preference ipv4 = findPreference(getString(R.string.pref_redirection_ipv4_key));
        assert ipv4 != null : PREFERENCE_NOT_FOUND;
        ipv4.setOnPreferenceChangeListener(
                (preference, newValue) -> validateRedirection(Inet4Address.class, (String) newValue));
        Preference ipv6 = findPreference(getString(R.string.pref_redirection_ipv6_key));
        assert ipv6 != null : PREFERENCE_NOT_FOUND;
        ipv6.setEnabled(ipv6Enabled);
        ipv6.setOnPreferenceChangeListener(
                (preference, newValue) -> validateRedirection(Inet6Address.class, (String) newValue));
    }

    private boolean validateRedirection(Class<? extends InetAddress> addressType, String redirection) {
        boolean valid;
        try {
            valid = addressType.isAssignableFrom(InetAddresses.forString(redirection).getClass());
        } catch (IllegalArgumentException exception) {
            valid = false;
        }
        if (!valid) {
            Toast.makeText(requireContext(), R.string.pref_redirection_invalid, LENGTH_SHORT).show();
        }
        return valid;
    }
}
