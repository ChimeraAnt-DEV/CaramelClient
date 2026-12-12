package org.chimeramc.client.util;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;

import androidx.core.content.FileProvider;

import java.io.File;

/**
 * The one place a local file or directory is handed to another app.
 *
 * <p>Both calls build an {@code ACTION_VIEW} intent with a {@code content:} uri from this app's
 * {@link FileProvider}, because a {@code file:} uri has not been readable by another app since
 * API 24 — the plain form opens a chooser that then fails. The intent is implicit (the user picks
 * the app), which lint flags as {@code UnsafeImplicitIntentLaunch}; that is intended here, so the
 * exception lives in one audited place rather than at each call site, the same way {@link UrlOpener}
 * holds the one for https links.
 */
public final class LocalFileOpener {

    /** The authority the AOSP Files app (and every OEM fork of it) publishes. */
    static final String EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents";

    private LocalFileOpener() {
    }

    /**
     * Opens {@code directory} in whatever app handles a folder.
     *
     * <p>Android has no public "open this directory" action, and the old single attempt —
     * {@code ACTION_VIEW} with the {@code resource/folder} MIME type — found no handler on most
     * devices, so every "Open folder" button silently did nothing. This tries the system Files app
     * first (a documents-provider URI it can navigate to), then the file-manager MIME type. When
     * neither is installed the path is copied to the clipboard so the press still produces
     * something the user can act on, and the caller is told it did not open.
     */
    public static boolean openFolder(Context context, File directory) {
        if (directory == null) return false;
        if (!directory.exists() && !directory.mkdirs()) return false;
        if (browseToFolder(context, directory)) return true;
        if (openInFilesApp(context, directory)) return true;
        if (openViaFileProvider(context, directory)) return true;
        if (view(context, directory, "resource/folder")) return true;
        copyPath(context, directory);
        return false;
    }

    /**
     * Asks the system Files app to open at {@code directory} through its own browse action.
     *
     * <p>{@code android.provider.action.BROWSE} with an initial documents URI is the only route the
     * AOSP DocumentsUI actually documents for "show this folder"; an {@code ACTION_VIEW} on a
     * directory URI is handled by fewer builds, which is why the buttons did nothing on most
     * devices. Only paths on primary external storage have a documents id, so internal folders skip
     * this and fall through.
     */
    private static boolean browseToFolder(Context context, File directory) {
        String id = documentIdFor(directory.getAbsolutePath());
        if (id == null) return false;
        try {
            Uri uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, id);
            Intent intent = new Intent("android.provider.action.BROWSE");
            intent.setData(uri);
            intent.putExtra("android.provider.extra.INITIAL_URI", uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            AppLog.warnOnce("LocalFileOpener", "browse:" + directory.getName(),
                    "No app handled the folder browse action", t);
            return false;
        }
    }

    /**
     * Hands the folder over as a {@code content:} uri this app owns.
     *
     * <p>This is the route that works for a directory the Files app cannot address — an instance
     * under the app's own files dir — because the provider grants the receiving app read access to
     * exactly this tree.
     */
    private static boolean openViaFileProvider(Context context, File directory) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    context, context.getPackageName() + ".fileprovider", directory);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            AppLog.warnOnce("LocalFileOpener", "provider:" + directory.getName(),
                    "No app could open the folder through the file provider", t);
            return false;
        }
    }

    /** Opens {@code file} as an image. Best-effort, like {@link #openFolder}. */
    public static boolean openImage(Context context, File file) {
        if (file == null) return false;
        return view(context, file, "image/*");
    }

    /**
     * The documents-provider id for {@code path}, or null when the path is not on primary storage.
     *
     * <p>The external-storage provider names every file relative to a volume root, so
     * {@code /storage/emulated/0/games/com.mojang} is {@code primary:games/com.mojang}. A path on
     * the app's internal data volume has no such id, and the provider route is skipped for it.
     */
    static String documentIdFor(String path) {
        if (path == null || path.isEmpty()) return null;
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (path.equals(root)) return "primary:";
        if (!path.startsWith(root + "/")) return null;
        return "primary:" + path.substring(root.length() + 1);
    }

    private static boolean openInFilesApp(Context context, File directory) {
        String id = documentIdFor(directory.getAbsolutePath());
        if (id == null) return false;
        try {
            Uri uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, id);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            AppLog.warnOnce("LocalFileOpener", "files:" + directory.getName(),
                    "No app could open the folder", t);
            return false;
        }
    }

    private static void copyPath(Context context, File directory) {
        try {
            ClipboardManager clipboard =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(
                    ClipData.newPlainText("folder path", directory.getAbsolutePath()));
        } catch (Throwable t) {
            AppLog.warnOnce("CaramelClient", "LocalFileOpener:copyPath",
                    "Could not copy the folder path to the clipboard", t);
        }
    }

    /**
     * {@code UnsafeImplicitIntentLaunch} is suppressed here on purpose and only here: the target is
     * whichever app the user has chosen for the type, so naming a component would defeat the point.
     * The uri is a {@code content:} uri scoped to this app's provider, which is what makes the
     * implicit launch safe.
     */
    @SuppressLint("UnsafeImplicitIntentLaunch")
    private static boolean view(Context context, File file, String mimeType) {
        if (context == null || !file.exists()) return false;
        try {
            Uri uri = FileProvider.getUriForFile(context,
                    context.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            AppLog.warnOnce("LocalFileOpener", "view:" + file.getName(),
                    "Could not open the file", t);
            return false;
        }
    }
}
