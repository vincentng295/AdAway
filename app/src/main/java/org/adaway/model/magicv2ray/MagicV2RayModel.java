package org.adaway.model.magicv2ray;

import static org.adaway.db.entity.ListType.REDIRECTED;
import static org.adaway.model.adblocking.AdBlockMethod.MAGIC_V2RAY;
import static org.adaway.model.error.HostError.MAGIC_V2RAY_FAIL;
import static org.adaway.model.error.HostError.MAGIC_V2RAY_MISSING;
import static org.adaway.model.error.HostError.MAGIC_V2RAY_OUTDATED;
import static org.adaway.model.error.HostError.REVERT_FAIL;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.adaway.R;
import org.adaway.db.AppDatabase;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.entity.HostEntry;
import org.adaway.helper.PreferenceHelper;
import org.adaway.model.adblocking.AdBlockMethod;
import org.adaway.model.adblocking.AdBlockModel;
import org.adaway.model.error.HostErrorException;
import org.adaway.util.AppExecutors;
import org.adaway.util.AppForeground;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import timber.log.Timber;

/**
 * Ad blocking through Magic V2Ray (connect API, level 3 or higher is required), replacing the old root hosts-file method.
 *
 * <p>Applying asks Magic V2Ray for a temporary session:
 * <ul>
 *   <li><b>node</b>: the user's node when Magic V2Ray is connected through one (it is requested again), else
 *       {@code freedom://localhost} ({@link NodePicker});</li>
 *   <li><b>overrides</b> ({@link MagicOverrides}): sniffing, DNS via proxy and Hijack DNS forced on, and the AdAway
 *       hosts written into the custom hosts override.</li>
 * </ul>
 * The session is temporary: Magic V2Ray never saves it and disconnecting restores the user's own setup.
 */
public class MagicV2RayModel extends AdBlockModel {
    /** Label shown by Magic V2Ray for our session. */
    static final String SESSION_NAME = "AdAway";

    private static volatile CompletableFuture<Boolean> pendingAccess;
    /** The user refused to share nodes: do not ask again until the process restarts. */
    private static volatile boolean accessRefused;

    private final HostEntryDao hostEntryDao;
    private BroadcastReceiver stateReceiver;

    public MagicV2RayModel(Context context) {
        super(context);
        this.hostEntryDao = AppDatabase.getInstance(context).hostEntryDao();
        this.stateReceiver = MagicV2Ray.listen(context, event -> refreshApplied());
        refreshApplied();
    }

    @Override
    public AdBlockMethod getMethod() {
        return MAGIC_V2RAY;
    }

    @Override
    public void apply() throws HostErrorException {
        setState(R.string.status_magicv2ray_prepare);
        MagicV2Ray.Info info = MagicV2Ray.info(this.context);
        if (!info.installed || !MagicV2Ray.available(this.context)) {
            this.applied.postValue(false);
            throw new HostErrorException(MAGIC_V2RAY_MISSING);
        }
        if (!info.isSupported()) {
            this.applied.postValue(false);
            throw new HostErrorException(MAGIC_V2RAY_OUTDATED);
        }
        boolean ipv6 = PreferenceHelper.getEnableIpv6(this.context);
        String ipv4Redirection = PreferenceHelper.getRedirectionIpv4(this.context);
        String ipv6Redirection = ipv6 ? PreferenceHelper.getRedirectionIpv6(this.context) : null;
        boolean extHosts = info.supportsExtHosts();
        android.net.Uri datUri = null;
        android.net.Uri overridesFile = null;
        String overrides = null;
        try {
            if (extHosts) {
                // Blocked hosts go into an on-device geoadaway.dat (no limit), hosts = "ext:geoadaway.dat:adblock"
                datUri = buildDat();
                overrides = MagicOverrides.buildWithDat(loadRedirected(), ipv4Redirection, ipv6Redirection);
            } else {
                // Magic V2Ray <= 219 knows no ext: host: every host is appended as a plain entry, sent as a file
                overridesFile = buildOverridesFile(ipv4Redirection, ipv6Redirection);
            }
        } catch (java.io.IOException e) {
            Timber.e(e, "Cannot build the files for Magic V2Ray.");
            throw new HostErrorException(MAGIC_V2RAY_FAIL);
        }
        // Which node?
        setState(R.string.status_magicv2ray_node);
        String uri = pickNode(info);
        boolean foreground = AppForeground.isForeground();
        if (!foreground && uri != null && NodePicker.isNodeId(uri)) {
            uri = null;                                  // nodeid:// is refused outside an activity: keep the selected node
        }
        // Connect (the user confirms in Magic V2Ray)
        setState(R.string.status_magicv2ray_connect);
        boolean sent;
        if (extHosts) {
            sent = foreground
                    ? MagicV2Ray.connectByIntent(this.context, uri, SESSION_NAME, overrides, GeoSiteWriter.FILE_NAME, datUri)
                    : MagicV2Ray.connectByBroadcast(this.context, uri, SESSION_NAME, overrides, GeoSiteWriter.FILE_NAME, datUri);
        } else {
            sent = MagicV2Ray.connectWithOverridesFile(this.context, foreground, uri, SESSION_NAME, overridesFile);
        }
        if (!sent) {
            throw new HostErrorException(MAGIC_V2RAY_FAIL);
        }
        Timber.i("Magic V2Ray session requested: node=%s, %s.", uri,
                extHosts ? "ext:" + GeoSiteWriter.FILE_NAME + " hosts" : "all hosts through overridesUri (versionCode "
                        + info.versionCode + ")");
        setState(R.string.status_magicv2ray_requested);
    }

    @Override
    public void revert() throws HostErrorException {
        setState(R.string.status_revert);
        MagicV2Ray.Info info = MagicV2Ray.info(this.context);
        if (isOurSession(info)
                && !MagicV2Ray.disconnect(this.context, AppForeground.isForeground())) {
            throw new HostErrorException(REVERT_FAIL);
        }
        this.applied.postValue(false);
        setState(R.string.status_magicv2ray_reverted);
    }

    @Override
    public boolean isRecordingLogs() {
        return false;
    }

    @Override
    public void setRecordingLogs(boolean recording) {
        // Not supported: Magic V2Ray does not expose DNS queries
    }

    @Override
    public List<String> getLogs() {
        return Collections.emptyList();
    }

    @Override
    public void clearLogs() {
        // Not supported
    }

    // ------------------------------------------------------------------ hosts

    /** Redirected hosts only (the user's own rules): small, sent as plain hosts entries. */
    private Map<String, List<String>> loadRedirected() {
        Map<String, List<String>> hosts = new LinkedHashMap<>();
        for (HostEntry entry : this.hostEntryDao.getAll()) {
            if (entry.getType() == REDIRECTED) {
                hosts.put(entry.getHost(), Collections.singletonList(entry.getRedirection()));
            }
        }
        return hosts;
    }

    /** Legacy (Magic V2Ray <= 219): cache/magic/overrides.json with every host as a plain entry, as a FileProvider uri. */
    private android.net.Uri buildOverridesFile(String ipv4, String ipv6) throws java.io.IOException {
        java.util.TreeSet<String> blocked = new java.util.TreeSet<>();
        for (HostEntry entry : this.hostEntryDao.getAll()) {
            if (entry.getType() != REDIRECTED) blocked.add(entry.getHost().toLowerCase(java.util.Locale.ROOT));
        }
        java.io.File dir = new java.io.File(this.context.getCacheDir(), "magic");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("mkdirs " + dir);
        java.io.File file = new java.io.File(dir, "overrides.json");
        int n;
        try (java.io.Writer out = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                new java.io.FileOutputStream(file), java.nio.charset.StandardCharsets.UTF_8), 1 << 16)) {
            n = MagicOverrides.writeAllHosts(out, loadRedirected(), blocked, ipv4, ipv6);
        }
        Timber.i("overrides.json built: %d hosts, %d KB.", n, file.length() / 1024);
        return androidx.core.content.FileProvider.getUriForFile(
                this.context, this.context.getPackageName() + ".magicfiles", file);
    }

    /** Builds cache/magic/geoadaway.dat from the BLOCKED entries on every apply, returns its FileProvider uri. */
    private android.net.Uri buildDat() throws java.io.IOException {
        java.util.TreeSet<String> blocked = new java.util.TreeSet<>();
        for (HostEntry entry : this.hostEntryDao.getAll()) {
            if (entry.getType() != REDIRECTED) blocked.add(entry.getHost().toLowerCase(java.util.Locale.ROOT));
        }
        java.io.File dir = new java.io.File(this.context.getCacheDir(), "magic");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("mkdirs " + dir);
        java.io.File dat = new java.io.File(dir, GeoSiteWriter.FILE_NAME);
        int n = GeoSiteWriter.write(dat, blocked);
        Timber.i("geoadaway.dat built: %d blocked hosts, %d KB.", n, dat.length() / 1024);
        return androidx.core.content.FileProvider.getUriForFile(
                this.context, this.context.getPackageName() + ".magicfiles", dat);
    }

    // ------------------------------------------------------------------ node

    /** @return the uri to send, or {@code null} to keep the node the user selected */
    private String pickNode(MagicV2Ray.Info info) {
        if (info.apiLevel >= 2 && info.has(MagicV2Ray.FEATURE_NODES)) {
            MagicV2Ray.ActiveNode node = MagicV2Ray.activeNode(this.context);
            if (node.permissionRequired() && !accessRefused && AppForeground.isForeground()) {
                if (askNodeAccess()) {
                    node = MagicV2Ray.activeNode(this.context);
                } else {
                    accessRefused = true;
                }
            }
            if (node.ok()) {
                String uri = NodePicker.pick(node.connected, node.source, node.uri);
                Timber.d("Active node: %s -> %s", node.connected ? node.source : "not connected", uri);
                return uri;
            }
        }
        return NodePicker.fallback(info.stateKnown, info.connected, info.sessionActive);
    }

    private boolean askNodeAccess() {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        pendingAccess = answer;
        try {
            this.context.startActivity(new Intent(this.context, MagicV2RayAccessActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return answer.get(120, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            Timber.w(e, "Node access request failed.");
            return false;
        } finally {
            pendingAccess = null;
        }
    }

    static void deliverAccessResult(boolean granted) {
        CompletableFuture<Boolean> answer = pendingAccess;
        if (answer != null) answer.complete(granted);
    }

    // ------------------------------------------------------------------ state

    private boolean isOurSession(MagicV2Ray.Info info) {
        if (!info.sessionActive) return false;
        String self = this.context.getPackageName();
        return self.equals(info.sessionCaller)
                || (info.sessionCaller.isEmpty() && SESSION_NAME.equals(info.sessionName));
    }

    private void refreshApplied() {
        AppExecutors.getInstance().diskIO().execute(() -> {
            MagicV2Ray.Info info = MagicV2Ray.info(this.context);
            this.applied.postValue(info.installed && info.connected && isOurSession(info));
        });
    }
}
