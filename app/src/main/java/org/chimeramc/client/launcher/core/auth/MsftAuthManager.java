package org.chimeramc.client.core.auth;

import android.content.Context;

import androidx.annotation.Nullable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.lenni0451.commons.httpclient.HttpClient;
import net.lenni0451.commons.httpclient.exceptions.HttpRequestException;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.bedrock.BedrockAuthManager;
import net.raphimc.minecraftauth.bedrock.model.MinecraftCertificateChain;
import net.raphimc.minecraftauth.msa.data.MsaConstants;
import net.raphimc.minecraftauth.msa.data.MsaEnvironment;
import net.raphimc.minecraftauth.msa.exception.MsaRequestException;
import net.raphimc.minecraftauth.msa.model.MsaApplicationConfig;
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode;
import net.raphimc.minecraftauth.msa.model.MsaToken;
import net.raphimc.minecraftauth.msa.request.MsaAuthCodeTokenRequest;
import net.raphimc.minecraftauth.msa.request.MsaDeviceCodeRequest;
import net.raphimc.minecraftauth.msa.request.MsaDeviceCodeTokenRequest;
import net.raphimc.minecraftauth.util.http.exception.ApiHttpRequestException;
import net.raphimc.minecraftauth.util.http.exception.InformativeHttpRequestException;
import net.raphimc.minecraftauth.xbl.exception.XblRequestException;
import net.raphimc.minecraftauth.xbl.model.XblUserProfile;
import net.raphimc.minecraftauth.xbl.model.XblXstsToken;

import org.chimeramc.client.BuildConfig;
import org.chimeramc.client.core.auth.storage.XalExporter;
import org.chimeramc.client.core.minecraft.LaunchLog;
import org.chimeramc.client.util.AppLog;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.net.ssl.SSLException;

public final class MsftAuthManager {
    public enum DeviceCodeState {
        WAITING,
        RETRYING,
        AUTHORIZED
    }

    private static final String TAG = "MsftAuthManager";

    /**
     * The version the launcher's own chain reports before any instance version is known.
     *
     * <p>{@code BedrockAuthManager} hands this string to the PlayFab session start, so it must name
     * the build being played. The launch preparer calls {@link #setActiveGameVersion} with the
     * selected instance's code; this default only covers sign-in from the launcher UI before a
     * launch. 1.26.66 is the newest Android release on mcpedl.org (19.11.2026); it is replaced by
     * the instance's own code on the next launch.
     */
    static final String DEFAULT_GAME_VERSION = "1.26.66";

    private static volatile String activeGameVersion = DEFAULT_GAME_VERSION;

    /**
     * The Bedrock Android title id, used for every sign-in flow.
     *
     * <p>The device-code and WebView flows already used {@code MsaConstants.BEDROCK_ANDROID_TITLE_ID};
     * the MSAL flow was handed the literal string {@code "YOUR_CLIENT_ID_HERE"} instead, so that
     * button could never complete a sign-in. Exposing the real id here means the three flows cannot
     * disagree about which application they are signing in as.
     */
    public static String bedrockClientId() {
        return MsaConstants.BEDROCK_ANDROID_TITLE_ID;
    }

    /**
     * Sets the Bedrock version the launcher's chain reports for the rest of the process.
     *
     * <p>The PlayFab session start carries it, so a launcher that reported 1.21.110 while launching
     * a 1.26.60 build described a client that is not the one running. Blank or unparseable input is
     * ignored rather than replacing a known-good value with nothing.
     */
    public static void setActiveGameVersion(String versionCode) {
        String normalized = normalizeGameVersion(versionCode);
        if (!normalized.isEmpty()) {
            activeGameVersion = normalized;
        }
    }

    /** The version the launcher's chain currently reports. */
    public static String activeGameVersion() {
        return activeGameVersion;
    }

    /**
     * Reduces a version label to the dotted form the session start expects.
     *
     * <p>{@code "26.66"} becomes {@code "1.26.66"}; {@code "1.26.60.4"} is unchanged; a channel
     * suffix ({@code "-beta"}, {@code "_RC3"}) is dropped. A label without at least two numeric
     * components is rejected with an empty string, so a placeholder cannot be reported as a version.
     */
    static String normalizeGameVersion(String versionCode) {
        if (versionCode == null) return "";
        String value = versionCode.trim();
        int end = 0;
        while (end < value.length()
                && (Character.isDigit(value.charAt(end)) || value.charAt(end) == '.')) {
            end++;
        }
        value = value.substring(0, end);
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.contains(".")) return "";
        if (!value.startsWith("1.")) value = "1." + value;
        return value;
    }

    /**
     * Completes the sign-in chain from an MSA access token obtained outside this library.
     *
     * <p>The library's {@code Builder.login(MsaToken)} seam takes a token obtained elsewhere and runs
     * everything after it — the Xbox Live exchange, the certificate chain — exactly as the
     * device-code path does. Kept for the XAL exporter's token hand-off; nothing in the launcher
     * reaches it today.
     *
     * @param accessToken  the MSA access token
     * @param expiresAtMs  its expiry, in wall-clock milliseconds
     * @param refreshToken the refresh token when one was issued, else null. A null refresh token
     *                     means the chain cannot renew itself later; {@link #refreshStoredAccount}
     *                     reports that rather than pretending otherwise.
     */
    public static BedrockAuthManager loginWithMsaToken(String accessToken,
                                                       long expiresAtMs,
                                                       @Nullable String refreshToken) throws Exception {
        if (TextUtils.isEmpty(accessToken)) {
            throw new IllegalArgumentException("MSAL returned no access token.");
        }
        HttpClient httpClient = createHttpClient();
        MsaApplicationConfig config = getAppConfig();
        net.raphimc.minecraftauth.msa.model.MsaToken msaToken =
                new net.raphimc.minecraftauth.msa.model.MsaToken(
                        expiresAtMs, accessToken, refreshToken);
        return BedrockAuthManager.create(httpClient, activeGameVersion)
                .msaApplicationConfig(config)
                .login(msaToken);
    }

    // --------------------------------------------------------------- sign-in freshness rule
    //
    // Inlined here rather than living in its own file: a serialised BedrockAuthManager is a
    // *snapshot* of the whole token chain, and BedrockAuthManager.fromJson() does not renew
    // anything. An account signed in a day ago therefore holds an expired certificate, and
    // XalExporter writes that stale snapshot into the game's XAL directory at launch — the game
    // then starts signed out, which is why a user who was already signed in kept being asked to
    // sign in again. refreshStoredAccount() below is what renews it.

    /**
     * How long a serialised chain is trusted without a refresh.
     *
     * <p>Bedrock's Minecraft certificate chain is valid for about 24 hours and the XSTS token for
     * roughly 12, so 12 hours means at most two refreshes a day while keeping margin before
     * anything actually expires.
     */
    public static final long TOKEN_MAX_TRUST_MS = 12L * 60L * 60L * 1000L;

    /**
     * Whether a stored chain must be refreshed before it is exported for a launch.
     *
     * @param lastUpdatedMs when the snapshot was written, or 0 when unknown
     * @param nowMs         the current wall clock
     */
    public static boolean shouldRefreshTokens(long lastUpdatedMs, long nowMs) {
        if (lastUpdatedMs <= 0) return true;   // never stamped: cannot be trusted
        if (nowMs <= 0) return false;          // a nonsense clock must not force a refresh loop
        final long age = nowMs - lastUpdatedMs;
        if (age < 0) return false;             // clock moved backwards: keep what we have
        return age >= TOKEN_MAX_TRUST_MS;
    }

    /**
     * Whether a stored chain has no Minecraft Services relying party.
     *
     * <p>That token is minted by {@link #refreshStoredAccount} and by a fresh sign-in now, but an
     * account saved by an older build carries none, and the export then omits
     * {@code rp://api.minecraftservices.com/} while nothing else about the account is stale. The
     * launch path refreshes such an account once regardless of its age instead of waiting out the
     * twelve-hour window.
     */
    public static boolean needsMinecraftServicesToken(String serializedAuthManager) {
        if (!hasUsableAuthMaterial(serializedAuthManager)) return false;
        try {
            JsonObject json = JsonParser.parseString(serializedAuthManager).getAsJsonObject();
            return !json.has("javaXstsToken") || json.get("javaXstsToken").isJsonNull();
        } catch (Exception unreadable) {
            AppLog.warnOnce(TAG, "MsftAuthManager:javaXstsProbe",
                    "Could not read the stored chain to check for the Minecraft Services token",
                    unreadable);
            return false;
        }
    }

    /** Whether a stored chain can be used at all (it exists and is the JSON the library writes). */
    public static boolean hasUsableAuthMaterial(String serializedAuthManager) {
        if (serializedAuthManager == null) return false;
        final String trimmed = serializedAuthManager.trim();
        return !trimmed.isEmpty() && trimmed.startsWith("{");
    }
    private static final long MIN_DEVICE_POLL_INTERVAL_MS = 1000L;
    /**
     * How often a wait re-checks the cancel flag.
     *
     * <p>The poll interval is minutes long, so a wait that only ended at its deadline would keep
     * the sign-in "in progress" long after the user backed out. The thread is also interrupted by
     * {@code Future.cancel(true)}, which ends the sleep immediately; this bound covers the paths
     * that cancel by flag alone.
     */
    private static final long CANCEL_CHECK_INTERVAL_MS = 100L;
    private static final long SLOW_DOWN_INCREMENT_MS = 5000L;
    private static final long MAX_TRANSIENT_RETRY_DELAY_MS = 10000L;
    private static final int ACCOUNT_NETWORK_RETRY_COUNT = 4;

    public static final String DEFAULT_CLIENT_ID = MsaConstants.BEDROCK_ANDROID_TITLE_ID;
    public static final String DEFAULT_SCOPE = MsaConstants.SCOPE_TITLE_AUTH;

    private MsftAuthManager() {
    }

    public static MsaApplicationConfig getAppConfig() {
        return new MsaApplicationConfig(
                DEFAULT_CLIENT_ID,
                DEFAULT_SCOPE,
                null,
                MsaEnvironment.LIVE.getNativeClientUrl(),
                MsaEnvironment.LIVE
        );
    }

    public static String buildAuthorizeUrl(String state) {
        MsaApplicationConfig config = getAppConfig();
        return Uri.parse(config.getEnvironment().getAuthorizeUrl())
                .buildUpon()
                .appendQueryParameter("client_id", config.getClientId())
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("response_mode", "query")
                .appendQueryParameter("scope", config.getScope())
                .appendQueryParameter("redirect_uri", config.getRedirectUri())
                .appendQueryParameter("state", state)
                .appendQueryParameter("display", "touch")
                .appendQueryParameter("prompt", "select_account")
                .build()
                .toString();
    }

    public static BedrockAuthManager loginWithCode(String code) throws Exception {
        if (TextUtils.isEmpty(code)) {
            throw new IllegalArgumentException("Microsoft returned an empty authorization code.");
        }
        HttpClient httpClient = createHttpClient();
        MsaApplicationConfig config = getAppConfig();
        MsaToken token = httpClient.executeAndHandle(new MsaAuthCodeTokenRequest(config, code));
        return BedrockAuthManager.create(httpClient, activeGameVersion)
                .msaApplicationConfig(config)
                .login(token);
    }

    public static BedrockAuthManager loginWithDeviceCode(
            Consumer<MsaDeviceCode> codeConsumer,
            Cancellation cancelled,
            Consumer<DeviceCodeState> stateConsumer
    ) throws Exception {
        HttpClient httpClient = createHttpClient();
        MsaApplicationConfig config = getAppConfig();
        MsaDeviceCode deviceCode = executeWithNetworkRetry(
                () -> httpClient.executeAndHandle(new MsaDeviceCodeRequest(config)),
                cancelled,
                null,
                ACCOUNT_NETWORK_RETRY_COUNT
        );
        if (codeConsumer != null) {
            codeConsumer.accept(deviceCode);
        }
        emitState(stateConsumer, DeviceCodeState.WAITING);

        long intervalMs = Math.max(MIN_DEVICE_POLL_INTERVAL_MS, deviceCode.getIntervalMs());
        long nextPollAt = SystemClock.elapsedRealtime() + intervalMs;
        int emptyBadRequestCount = 0;
        int transientFailureCount = 0;

        while (!deviceCode.isExpired()) {
            ensureNotCancelled(cancelled);
            sleepUntil(nextPollAt, cancelled);
            ensureNotCancelled(cancelled);

            try {
                MsaToken token = httpClient.executeAndHandle(new MsaDeviceCodeTokenRequest(config, deviceCode));
                emitState(stateConsumer, DeviceCodeState.AUTHORIZED);
                return BedrockAuthManager.create(httpClient, activeGameVersion)
                        .msaApplicationConfig(config)
                        .login(token);
            } catch (MsaRequestException e) {
                transientFailureCount = 0;
                String error = normalizeError(e.getError());
                int status = e.getResponse() != null ? e.getResponse().getStatusCode() : 0;
                if ("authorization_pending".equals(error) || (status == 400 && TextUtils.isEmpty(error))) {
                    emitState(stateConsumer, DeviceCodeState.WAITING);
                    nextPollAt = SystemClock.elapsedRealtime() + intervalMs;
                    continue;
                }
                if ("slow_down".equals(error)) {
                    intervalMs += SLOW_DOWN_INCREMENT_MS;
                    emitState(stateConsumer, DeviceCodeState.WAITING);
                    nextPollAt = SystemClock.elapsedRealtime() + intervalMs;
                    continue;
                }
                if ("temporarily_unavailable".equals(error)) {
                    emitState(stateConsumer, DeviceCodeState.RETRYING);
                    nextPollAt = SystemClock.elapsedRealtime() + intervalMs;
                    continue;
                }
                if ("authorization_declined".equals(error)) {
                    throw new SecurityException("Microsoft sign-in was declined.", e);
                }
                if ("bad_verification_code".equals(error)) {
                    throw new SecurityException("Microsoft rejected the device code. Start sign-in again.", e);
                }
                if ("expired_token".equals(error)) {
                    throw new TimeoutException("The Microsoft device code expired. Start sign-in again.");
                }
                throw e;
            } catch (InformativeHttpRequestException e) {
                int status = e.getResponse() != null ? e.getResponse().getStatusCode() : 0;
                if (status == 400) {
                    emptyBadRequestCount++;
                    transientFailureCount = 0;
                    if (emptyBadRequestCount % 5 == 0) {
                        intervalMs += SLOW_DOWN_INCREMENT_MS;
                    }
                    emitState(stateConsumer, DeviceCodeState.WAITING);
                    nextPollAt = SystemClock.elapsedRealtime() + intervalMs;
                    continue;
                }
                if (isRetryableHttpStatus(status)) {
                    transientFailureCount++;
                    emitState(stateConsumer, DeviceCodeState.RETRYING);
                    nextPollAt = SystemClock.elapsedRealtime() + transientRetryDelay(intervalMs, transientFailureCount);
                    continue;
                }
                throw e;
            } catch (Exception e) {
                if (isTransientNetworkFailure(e)) {
                    transientFailureCount++;
                    emitState(stateConsumer, DeviceCodeState.RETRYING);
                    nextPollAt = SystemClock.elapsedRealtime() + transientRetryDelay(intervalMs, transientFailureCount);
                    continue;
                }
                throw e;
            }
        }

        throw new TimeoutException("The Microsoft device code expired. Start sign-in again.");
    }

    public static BedrockAuthManager refreshAndAuth(MsftAccountStore.MsftAccount account) throws Exception {
        if (account == null || TextUtils.isEmpty(account.serializedAuthManager)) {
            throw new IllegalArgumentException("Account data is missing or damaged.");
        }
        HttpClient httpClient = createHttpClient();
        JsonObject json = JsonParser.parseString(account.serializedAuthManager).getAsJsonObject();
        BedrockAuthManager authManager = BedrockAuthManager.fromJson(httpClient, activeGameVersion, json);
        authManager.getMinecraftCertificateChain().getUpToDate();
        return authManager;
    }

    /**
     * The account's Xbox Live XSTS token, for a PeopleHub read.
     *
     * <p>Reuses the deserialize path {@link #refreshAndAuth} uses, so the token is the account's own
     * — the relying party is {@code http://xboxlive.com}, which is what PeopleHub accepts. The call
     * refreshes the token if it has expired, so it can hit the network and must run off the UI thread.
     *
     * @return a two-element array {@code {userHash, token}}, or null when the account cannot produce
     *     one (missing or damaged account data, or a failed refresh).
     */
    /**
     * Refreshes a stored account's sign-in material and writes the renewed chain back.
     *
     * <p><b>Why this exists.</b> A serialised {@code BedrockAuthManager} is a snapshot of the whole
     * token chain (MSA, XBL, XSTS, the Minecraft certificate), and every step in it has its own
     * expiry. Reading the snapshot back does <em>not</em> renew anything, so an account signed in a
     * day or two ago holds an expired certificate. Exporting that snapshot as-is gives the game a
     * sign-in it rejects, which is why a user who was already signed in kept being asked to sign in
     * again. {@link BedrockAuthManager#fromJson} plus {@code getUpToDate()} on each step is what
     * actually renews, and the renewed chain is what gets serialised back.
     *
     * <p>Best-effort by contract: a failure returns false and leaves the stored material untouched,
     * so a launch with no network still exports the previous chain rather than nothing. That is the
     * same fail-open choice {@code XalExporter} already makes.
     *
     * @return true when the stored chain was refreshed and rewritten.
     */
    public static boolean refreshStoredAccount(Context context, MsftAccountStore.MsftAccount account) {
        if (context == null || account == null) return false;
        if (!hasUsableAuthMaterial(account.serializedAuthManager)) return false;
        try {
            HttpClient httpClient = createHttpClient();
            JsonObject json = JsonParser.parseString(account.serializedAuthManager).getAsJsonObject();
            // The game may have rotated the refresh token last session. Take its copy before we
            // refresh, or redeeming our stale one invalidates the credential the game now holds.
            if (XalExporter.importRefreshToken(context, account, json)) {
                account.serializedAuthManager = json.toString();
                MsftAccountStore.updateAuthMaterial(context, account.id, account.serializedAuthManager);
            }
            BedrockAuthManager authManager = BedrockAuthManager.fromJson(httpClient, activeGameVersion, json);

            // Touch every step so each renews if it is near expiry, then serialise the result. The
            // certificate chain is the one the game validates, so it is the last to be pulled.
            // The XBL token has no public accessor; it is pulled implicitly by the XSTS request,
            // which is the step that actually needs it. Every relying party the exporter writes is
            // renewed here, or the export would hand the game a fresh certificate next to a stale
            // per-service token.
            authManager.getMsaToken().getUpToDate();
            authManager.getXboxLiveXstsToken().getUpToDate();
            // The Bedrock XSTS token is the one authorised for multiplayer.minecraft.net, and the
            // certificate chain below is minted from it.
            authManager.getBedrockXstsToken().getUpToDate();
            // Per-service tokens are best-effort: PlayFab is telemetry and Realms is only used when
            // the player opens Realms, so neither may fail the refresh. They are logged rather than
            // swallowed, so a persistent failure is visible.
            refreshBestEffort(context, "PlayFab", authManager.getPlayFabXstsToken());
            refreshBestEffort(context, "Realms", authManager.getRealmsXstsToken());
            authManager.getMinecraftCertificateChain().getUpToDate();

            JsonObject refreshedJson = BedrockAuthManager.toJson(authManager);
            // The Minecraft Services relying party needs a Java XSTS exchange, which the Bedrock
            // chain does not perform. Mint it once per refresh and keep it in the same snapshot:
            // the exporter runs offline and cannot mint it itself.
            mergeMinecraftServicesXsts(httpClient, refreshedJson);

            MsftAccountStore.updateAuthMaterial(context, account.id, refreshedJson.toString());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Could not refresh the stored sign-in material", t);
            // Surface the rejection in launch_debug.log: an HTTP/XSTS status here is exactly the
            // evidence the Diagnostics screen needs when the in-game servers tab comes up empty.
            logLaunch(context, "Sign-in refresh failed: " + describeAuthError(t));
            return false;
        }
    }

    /**
     * Renews one optional relying party without failing the whole refresh.
     *
     * <p>The outcome is written to {@code launch_debug.log} as well as logcat: a rejected PlayFab
     * or Realms token is the usual reason the in-game servers tab has no featured servers, and the
     * exception carries the HTTP status that explains it.
     */
    private static void refreshBestEffort(
            Context context, String name,
            net.raphimc.minecraftauth.util.holder.Holder<XblXstsToken> holder) {
        try {
            holder.getUpToDate();
            logLaunch(context, name + " token refreshed for this launch");
        } catch (Exception e) {
            Log.w(TAG, name + " token unavailable during refresh", e);
            logLaunch(context, name + " token refresh failed: " + describeAuthError(e));
        }
    }

    /** Appends one line to {@code launch_debug.log}, best-effort. */
    private static void logLaunch(Context context, String message) {
        if (context == null) return;
        try {
            LaunchLog.append(context.getApplicationContext(), message);
        } catch (Throwable ignored) {
            // The log sink is best-effort; diagnostics must never break the refresh.
        }
    }

    /** A short, status-carrying description of an auth failure for {@code launch_debug.log}. */
    private static String describeAuthError(Throwable error) {
        if (error == null) return "unknown error";
        String type = error.getClass().getSimpleName();
        String message = error.getMessage();
        return (message == null || message.isEmpty()) ? type : type + ": " + message;
    }

    /**
     * Adds the Minecraft Services XSTS token to a Bedrock snapshot.
     *
     * <p>Both chains read the same base keys ({@code msaApplicationConfig}, {@code deviceType},
     * {@code deviceKeyPair}, {@code deviceId}, {@code msaToken}), so the Bedrock snapshot can be
     * read as a Java one and the Java chain mints {@code rp://api.minecraftservices.com/} from it
     * without a second sign-in. The token is stored under {@code javaXstsToken}, the key the Java
     * chain itself uses, so a later refresh reuses it instead of minting another.
     *
     * <p>Best-effort: a failure leaves the snapshot without that relying party, which the exporter
     * reports honestly rather than faking.
     */
    private static void mergeMinecraftServicesXsts(HttpClient httpClient, JsonObject bedrockJson) {
        try {
            net.raphimc.minecraftauth.java.JavaAuthManager javaAuth =
                    net.raphimc.minecraftauth.java.JavaAuthManager.fromJson(httpClient, bedrockJson);
            XblXstsToken token = javaAuth.getJavaXstsToken().getUpToDate();
            if (token != null) {
                bedrockJson.add("javaXstsToken", XblXstsToken.toJson(token));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Minecraft Services XSTS token unavailable during refresh", t);
        }
    }

    /**
     * Mints the Minecraft Services bearer for a stored account.
     *
     * <p>The official profile endpoint ({@code api.minecraftservices.com/minecraft/profile}) needs a
     * Minecraft token, not the Bedrock one: Bedrock's XSTS is authorised for
     * {@code multiplayer.minecraft.net}, so it is rejected there. The Minecraft token comes from a
     * separate XSTS exchange against {@code rp://api.minecraftservices.com/}, which the auth library
     * exposes as {@link net.raphimc.minecraftauth.java.JavaAuthManager}.
     *
     * <p>The Bedrock snapshot and the Java snapshot share the same base keys
     * ({@code msaApplicationConfig}, {@code deviceType}, {@code deviceKeyPair}, {@code deviceId},
     * {@code msaToken}, {@code xblDeviceToken}, {@code xblUserToken}), and both carry
     * {@code xboxLiveXstsToken}. So a Bedrock snapshot can be read as a Java one, and the Java chain
     * mints its own token from the shared MSA token rather than needing a second sign-in.
     *
     * <p>Blocking (two network exchanges on a cold token), so the caller must run it off the UI
     * thread. Returns null when no token can be minted, so the caller falls back rather than failing.
     *
     * @return a ready {@code Bearer <token>} header value, or null
     */
    public static String minecraftServicesBearer(MsftAccountStore.MsftAccount account) {
        if (account == null || !hasUsableAuthMaterial(account.serializedAuthManager)) return null;
        try {
            HttpClient httpClient = createHttpClient();
            JsonObject json = JsonParser.parseString(account.serializedAuthManager).getAsJsonObject();
            net.raphimc.minecraftauth.java.JavaAuthManager javaAuth =
                    net.raphimc.minecraftauth.java.JavaAuthManager.fromJson(httpClient, json);
            net.raphimc.minecraftauth.java.model.MinecraftToken token =
                    javaAuth.getMinecraftToken().getUpToDate();
            if (token == null) return null;
            String header = token.getAuthorizationHeader();
            return TextUtils.isEmpty(header) ? null : header;
        } catch (Throwable t) {
            // A profile-less account, a network failure or a shape change: report "no token" so the
            // caller uses the legacy lookup rather than losing the skin.
            Log.w(TAG, "Could not mint the Minecraft Services bearer", t);
            return null;
        }
    }

    public static String[] xboxLiveXsts(MsftAccountStore.MsftAccount account) {
        if (account == null || TextUtils.isEmpty(account.serializedAuthManager)) return null;
        try {
            HttpClient httpClient = createHttpClient();
            JsonObject json = JsonParser.parseString(account.serializedAuthManager).getAsJsonObject();
            BedrockAuthManager authManager = BedrockAuthManager.fromJson(httpClient, activeGameVersion, json);
            net.raphimc.minecraftauth.xbl.model.XblXstsToken xsts =
                    authManager.getXboxLiveXstsToken().getUpToDate();
            if (xsts == null) return null;
            String token = xsts.getToken();
            String userHash = xsts.getUserHash();
            if (TextUtils.isEmpty(token) || TextUtils.isEmpty(userHash)) return null;
            return new String[] { userHash, token };
        } catch (Throwable t) {
            Log.w(TAG, "Could not mint the Xbox Live XSTS token", t);
            return null;
        }
    }

    public static MsftAccountStore.MsftAccount saveAccountAndActivateWithRetry(
            Context context,
            BedrockAuthManager authManager,
            Cancellation cancelled,
            Runnable retryCallback
    ) throws Exception {
        return executeWithNetworkRetry(
                () -> saveAccountAndActivate(context, authManager),
                cancelled,
                retryCallback,
                ACCOUNT_NETWORK_RETRY_COUNT
        );
    }

    public static MsftAccountStore.MsftAccount saveAccountAndActivate(Context context, BedrockAuthManager authManager) throws Exception {
        MsftAccountStore.MsftAccount account = saveAccountOrThrow(context, authManager);
        MsftAccountStore.setActive(context, account.id);
        // A completed sign-in is the one-line consent for the account skin lookup: the player chose
        // to use their own Microsoft identity, so the launcher may show that identity's skin. Without
        // this the lookup stayed default-off and the preview could never resolve the real skin — the
        // "3D skin is not my actual Minecraft skin" report. The Cosmetics panel can still turn it off.
        try {
            org.chimeramc.client.core.cosmetics.AccountSkinService.setEnabled(context, true);
            org.chimeramc.client.core.cosmetics.AccountSkinService.refreshIfStale(context);
        } catch (Throwable t) {
            AppLog.warnOnce("CaramelClient", "MsftAuthManager:skinLookupOnSignIn",
                    "Could not enable the account skin lookup after sign-in", t);
        }
        MsftAccountStore.MsftAccount active = MsftAccountStore.find(context, account.id);
        return active != null ? active : account;
    }

    public static MsftAccountStore.MsftAccount saveAccountOrThrow(Context context, BedrockAuthManager authManager) throws Exception {
        if (context == null || authManager == null) {
            throw new IllegalArgumentException("Authentication result is missing.");
        }

        XblUserProfile profile = authManager.getXboxUserProfile().getUpToDate();
        MinecraftCertificateChain certificateChain = authManager.getMinecraftCertificateChain().getUpToDate();

        String msaUserId = profile.getId();
        if (TextUtils.isEmpty(msaUserId)) {
            msaUserId = certificateChain.getIdentityXuid();
        }
        if (TextUtils.isEmpty(msaUserId)) {
            throw new IllegalStateException("Microsoft did not return an account identifier.");
        }

        String gamertag = profile.getSettings().get("Gamertag");
        String avatarUrl = profile.getSettings().get("AppDisplayPicRaw");
        String minecraftUsername = certificateChain.getIdentityDisplayName();
        String xuid = certificateChain.getIdentityXuid();

        try {
            authManager.getPlayFabXstsToken().getUpToDate();
        } catch (Exception e) {
            Log.w(TAG, "PlayFab token unavailable", e);
        }
        try {
            authManager.getRealmsXstsToken().getUpToDate();
        } catch (Exception e) {
            Log.w(TAG, "Realms token unavailable", e);
        }
        authManager.getXboxLiveXstsToken().getUpToDate();

        JsonObject snapshot = BedrockAuthManager.toJson(authManager);
        // Minted here as well as on a refresh: the export runs offline and cannot mint it, and a
        // fresh sign-in can sit in the store for twelve hours before anything refreshes it, so
        // without this a new account reached the game with no rp://api.minecraftservices.com/.
        mergeMinecraftServicesXsts(createHttpClient(), snapshot);
        String serialized = snapshot.toString();
        MsftAccountStore.MsftAccount account = MsftAccountStore.addOrUpdate(
                context,
                msaUserId,
                gamertag,
                minecraftUsername,
                xuid,
                avatarUrl,
                serialized
        );
        if (account == null) {
            throw new IllegalStateException("The Microsoft account could not be saved.");
        }
        return account;
    }

    public static void saveAccount(Context context, BedrockAuthManager authManager) {
        try {
            saveAccountOrThrow(context, authManager);
        } catch (Exception e) {
            Log.e(TAG, "Failed to save account", e);
        }
    }

    public static String describeError(Throwable throwable) {
        Throwable error = unwrap(throwable);

        if (error instanceof CancellationException || error instanceof InterruptedException) {
            return "Microsoft sign-in was cancelled.";
        }
        if (error instanceof UnknownHostException) {
            return "No internet connection or Microsoft could not be reached.";
        }
        if (error instanceof SocketTimeoutException || error instanceof TimeoutException) {
            return "Microsoft sign-in timed out. Check your connection and try again.";
        }
        if (error instanceof SSLException) {
            return "A secure connection to Microsoft could not be established.";
        }
        if (error instanceof XblRequestException) {
            XblRequestException xblError = (XblRequestException) error;
            String message = xblError.getErrorMessage();
            if (!TextUtils.isEmpty(message) && !"An unknown error occurred".equals(message)) {
                return message;
            }
            return "Xbox rejected this account. Check the account's Xbox profile, age, family, region, and privacy settings.";
        }
        if (error instanceof MsaRequestException) {
            MsaRequestException msaError = (MsaRequestException) error;
            String code = normalizeError(msaError.getError());
            if ("invalid_grant".equals(code)) {
                return "The Microsoft sign-in session expired or was already used. Start sign-in again.";
            }
            if ("access_denied".equals(code) || "authorization_declined".equals(code)) {
                return "Microsoft sign-in was cancelled or declined.";
            }
            if ("expired_token".equals(code)) {
                return "The Microsoft sign-in code expired. Start sign-in again.";
            }
            if ("bad_verification_code".equals(code)) {
                return "Microsoft rejected the device code. Start sign-in again.";
            }
            if (!TextUtils.isEmpty(msaError.getErrorMessage())) {
                return msaError.getErrorMessage();
            }
        }
        if (error instanceof ApiHttpRequestException) {
            ApiHttpRequestException apiError = (ApiHttpRequestException) error;
            if (!TextUtils.isEmpty(apiError.getErrorMessage())) {
                return apiError.getErrorMessage();
            }
        }
        if (error instanceof HttpRequestException) {
            HttpRequestException requestError = (HttpRequestException) error;
            int status = requestError.getResponse() != null ? requestError.getResponse().getStatusCode() : 0;
            if (status == 400) {
                return "Microsoft rejected the sign-in request. Start a new sign-in or use Device Code login.";
            }
            if (status == 401) {
                return "The Microsoft session expired. Sign in again.";
            }
            if (status == 403) {
                return "Microsoft or Xbox denied access for this account.";
            }
            if (status == 429) {
                return "Too many sign-in attempts. Wait a moment and try again.";
            }
            if (status >= 500) {
                return "Microsoft or Xbox is temporarily unavailable. Try again later.";
            }
        }

        String message = error != null ? error.getMessage() : null;
        if (TextUtils.isEmpty(message) || "{}".equals(message.trim())) {
            return "Microsoft sign-in failed. Start a new sign-in or use Device Code login.";
        }
        return message;
    }

    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    private static <T> T executeWithNetworkRetry(
            ThrowingSupplier<T> supplier,
            Cancellation cancelled,
            Runnable retryCallback,
            int maxAttempts
    ) throws Exception {
        int attempt = 0;
        while (true) {
            ensureNotCancelled(cancelled);
            try {
                return supplier.get();
            } catch (Exception e) {
                attempt++;
                if (attempt >= maxAttempts || !isTransientNetworkFailure(e)) {
                    throw e;
                }
                if (retryCallback != null) {
                    retryCallback.run();
                }
                sleepWithCancellation(Math.min(MAX_TRANSIENT_RETRY_DELAY_MS, 1000L << Math.min(3, attempt - 1)), cancelled);
            }
        }
    }

    private static boolean isTransientNetworkFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SSLException) {
                return false;
            }
            current = current.getCause();
        }
        current = throwable;
        while (current != null) {
            if (current instanceof UnknownHostException
                    || current instanceof SocketTimeoutException
                    || current instanceof ConnectException
                    || current instanceof NoRouteToHostException
                    || current instanceof SocketException) {
                return true;
            }
            if (current instanceof HttpRequestException) {
                HttpRequestException requestException = (HttpRequestException) current;
                int status = requestException.getResponse() != null
                        ? requestException.getResponse().getStatusCode()
                        : 0;
                if (status == 0 || isRetryableHttpStatus(status)) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isRetryableHttpStatus(int status) {
        return status == 408 || status == 425 || status == 429 || status >= 500;
    }

    private static long transientRetryDelay(long baseIntervalMs, int failureCount) {
        long extra = 1000L << Math.min(3, Math.max(0, failureCount - 1));
        return Math.min(MAX_TRANSIENT_RETRY_DELAY_MS, Math.max(baseIntervalMs, extra));
    }

    private static void emitState(Consumer<DeviceCodeState> consumer, DeviceCodeState state) {
        if (consumer != null) {
            consumer.accept(state);
        }
    }

    private static HttpClient createHttpClient() {
        String version = TextUtils.isEmpty(BuildConfig.VERSION_NAME) ? "unknown" : BuildConfig.VERSION_NAME;
        return MinecraftAuth.createHttpClient("CaramelClient/" + version + " Android");
    }

    private static String normalizeError(String error) {
        return error == null ? "" : error.trim().toLowerCase(Locale.ROOT);
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        Throwable requestError = null;
        while (current != null) {
            if (current instanceof UnknownHostException
                    || current instanceof SocketTimeoutException
                    || current instanceof SSLException
                    || current instanceof TimeoutException
                    || current instanceof InterruptedException
                    || current instanceof CancellationException
                    || current instanceof MsaRequestException
                    || current instanceof XblRequestException) {
                return current;
            }
            if (current instanceof HttpRequestException) {
                requestError = current;
            }
            Throwable cause = current.getCause();
            if (cause == null || cause == current) {
                break;
            }
            current = cause;
        }
        return requestError != null ? requestError : current != null ? current : throwable;
    }

    private static void ensureNotCancelled(Cancellation cancelled) throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.isCancelled())) {
            throw new InterruptedException("Microsoft sign-in was cancelled.");
        }
    }

    private static void sleepWithCancellation(long delayMs, Cancellation cancelled) throws InterruptedException {
        sleepUntil(SystemClock.elapsedRealtime() + Math.max(0L, delayMs), cancelled);
    }

    /**
     * Waits out a deadline while staying cancellable.
     *
     * <p>A signalling {@link Cancellation} wakes the wait the moment the user backs out; one that
     * only carries a predicate still falls back to {@link #CANCEL_CHECK_INTERVAL_MS}, so the bound
     * is a floor rather than the mechanism. The interrupt check is first and is what makes
     * {@code Future.cancel(true)} take effect immediately.
     */
    private static void sleepUntil(long targetTimeMs, Cancellation cancelled) throws InterruptedException {
        Cancellation wait = cancelled == null ? Cancellation.none() : cancelled;
        while (true) {
            ensureNotCancelled(cancelled);
            long remaining = targetTimeMs - SystemClock.elapsedRealtime();
            if (remaining <= 0L) {
                return;
            }
            wait.awaitSignal(Math.min(remaining, CANCEL_CHECK_INTERVAL_MS));
        }
    }
}
