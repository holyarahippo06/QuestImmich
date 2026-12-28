package de.hipposerver.questimmich;

import android.content.Context;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import org.json.JSONObject;

import java.io.File;

public class HookInit implements IXposedHookLoadPackage {
    private static volatile String cachedAlbumName = null;
    private static volatile String cachedAlbumId = null;

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!"com.oculus.metacam".equals(lpparam.packageName)) return;

        final XSharedPreferences prefs = new XSharedPreferences("de.hipposerver.questimmich", ImmichClient.PREF_FILE);
        XposedBridge.log("[QuestImmich] Loaded v2.1 inside com.oculus.metacam!");

        // Hook doWork FIRST — only force sync flags if doWork hook succeeded so we never fail open to Meta!
        XposedHelpers.findAndHookMethod(
            "com.oculus.systemutilities.simplemediauploader.SimpleUploadMediaWorker",
            lpparam.classLoader,
            "doWork",
            new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object worker = param.thisObject;
                        Context context = (Context) XposedHelpers.getObjectField(worker, "mContext");
                        Object workerParams = XposedHelpers.getObjectField(worker, "mWorkerParams");
                        Object inputData = XposedHelpers.getObjectField(workerParams, "A01");
                        String filePath = (String) XposedHelpers.callMethod(inputData, "A02", "file_path");

                        Class<?> utilsCls = XposedHelpers.findClass(
                            "com.oculus.systemutilities.simplemediauploader.SimpleMediaSyncUtils",
                            lpparam.classLoader
                        );
                        Class<?> workerCls = XposedHelpers.findClass(
                            "com.oculus.systemutilities.simplemediauploader.SimpleUploadMediaWorker",
                            lpparam.classLoader
                        );
                        Class<?> cls1p4 = XposedHelpers.findClass("X.1p4", lpparam.classLoader);
                        Class<?> cls1G5 = XposedHelpers.findClass("X.1G5", lpparam.classLoader);

                        if (filePath == null || !new File(filePath).exists()) {
                            param.setResult(XposedHelpers.newInstance(cls1G5));
                            return;
                        }

                        try {
                            prefs.reload();
                            String extUrl = prefs.getString(ImmichClient.KEY_EXTERNAL_URL, "");
                            String lanIp = prefs.getString(ImmichClient.KEY_LAN_IP, "");
                            String apiKey = prefs.getString(ImmichClient.KEY_API_KEY, "");
                            String albumName = prefs.getString(ImmichClient.KEY_ALBUM_NAME, "Quest");

                            ImmichClient.Config cfg = new ImmichClient.Config(extUrl, lanIp, apiKey, albumName);
                            if (cfg.externalUrl.isEmpty() || cfg.apiKey.isEmpty()) {
                                XposedBridge.log("[QuestImmich] Not configured yet — open Quest Immich app to set URL & API Key.");
                                param.setResult(XposedHelpers.newInstance(cls1G5));
                                return;
                            }

                            String checksum = (String) XposedHelpers.callStaticMethod(utilsCls, "getFileChecksum", context, filePath);
                            boolean synced = (Boolean) XposedHelpers.callStaticMethod(utilsCls, "fileIsAlreadySynced", context, null, checksum, true);
                            if (synced) {
                                param.setResult(XposedHelpers.callStaticMethod(cls1p4, "A01", filePath));
                                return;
                            }

                            boolean useLan = ImmichClient.isLanDirectReachable(cfg);
                            ImmichClient.HttpResponse res = ImmichClient.uploadFile(cfg, useLan, filePath);
                            XposedBridge.log("[QuestImmich] Upload HTTP " + res.code + " (" + (useLan ? "LAN" : "EXT") + "): " + res.body);

                            if (res.code == 200 || res.code == 201) {
                                String assetId = new JSONObject(res.body).optString("id", "");
                                if (!cfg.albumName.isEmpty() && !assetId.isEmpty()) {
                                    try {
                                        if (cachedAlbumId == null || !cfg.albumName.equals(cachedAlbumName)) {
                                            cachedAlbumId = ImmichClient.findOrCreateAlbum(cfg, useLan, cfg.albumName);
                                            cachedAlbumName = cfg.albumName;
                                        }
                                        try {
                                            ImmichClient.addAssetToAlbum(cfg, useLan, cachedAlbumId, assetId);
                                        } catch (Exception retry) {
                                            if (retry.getMessage() != null && retry.getMessage().contains("(404)")) {
                                                cachedAlbumId = ImmichClient.findOrCreateAlbum(cfg, useLan, cfg.albumName);
                                                ImmichClient.addAssetToAlbum(cfg, useLan, cachedAlbumId, assetId);
                                            } else {
                                                throw retry;
                                            }
                                        }
                                        XposedBridge.log("[QuestImmich] Added " + assetId + " to album '" + cfg.albumName + "'");
                                    } catch (Throwable albErr) {
                                        XposedBridge.log("[QuestImmich] Album add note: " + albErr);
                                    }
                                }

                                context.getSharedPreferences("media_sync_state", 0).edit().putInt(checksum, 30).apply();
                                try {
                                    XposedHelpers.callStaticMethod(workerCls, "updateGalleryCacheWithCloudMetadata", context, checksum, "immich");
                                    XposedHelpers.callMethod(worker, "sendMediaSyncProgressToClient", context, 1.0f, filePath, 1, checksum);
                                } catch (Throwable ignored) {}
                                param.setResult(XposedHelpers.callStaticMethod(cls1p4, "A01", filePath));
                                return;
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("[QuestImmich] Upload failed: " + t);
                            XposedBridge.log(t);
                        }
                        param.setResult(XposedHelpers.newInstance(cls1G5));
                    } catch (Throwable fatal) {
                        XposedBridge.log("[QuestImmich] Fatal hook error (preventing fallback to Meta): " + fatal);
                        XposedBridge.log(fatal);
                        param.setThrowable(fatal);
                    }
                }
            }
        );

        // Only force-enable sync once doWork is safely hooked
        XposedHelpers.findAndHookMethod(
            "com.oculus.systemutilities.simplemediauploader.SimpleMediaSyncUtils",
            lpparam.classLoader,
            "isAllowedToSync",
            "com.oculus.os.PreferencesManager",
            "com.oculus.systemutilities.MediaSyncLogger",
            XC_MethodReplacement.returnConstant(Boolean.TRUE)
        );

        XposedHelpers.findAndHookMethod(
            "com.oculus.systemutilities.simplemediauploader.SimpleMediaSyncUtils",
            lpparam.classLoader,
            "mediaSyncIsEnabled",
            "com.oculus.os.PreferencesManager",
            XC_MethodReplacement.returnConstant(Boolean.TRUE)
        );
    }
}
