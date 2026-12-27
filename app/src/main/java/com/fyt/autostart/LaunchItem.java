package com.fyt.autostart;

public class LaunchItem {
    public static final String TYPE_APP = "app";
    public static final String TYPE_VOLUME = "volume";
    public static final String TYPE_MEDIA_KEY = "media_key";
    public static final String TYPE_PLAYLIST_SEARCH = "playlist_search";

    public static final String MEDIA_PLAY = "play";
    public static final String MEDIA_PAUSE = "pause";
    public static final String MEDIA_NEXT = "next";
    public static final String MEDIA_PREVIOUS = "previous";

    public static final String MEDIA_TARGET_AUTO_PREVIOUS = "__AUTO_PREVIOUS__";

    private String type;
    private String packageName;
    private String appName;
    private int delaySeconds;

    // Control action & launch strategy parameters
    private int volumePercent = 50;
    private String mediaAction = MEDIA_PLAY;
    private String searchQuery = "";
    private String targetPackage = "";
    private String targetAppName = "";
    private boolean recreateTask = false;

    public LaunchItem(String packageName, String appName, int delaySeconds) {
        this.type = TYPE_APP;
        this.packageName = packageName;
        this.appName = appName;
        this.delaySeconds = clampDelay(delaySeconds);
    }

    private LaunchItem(String type, int delaySeconds) {
        this.type = type;
        this.packageName = "";
        this.appName = "";
        this.delaySeconds = clampDelay(delaySeconds);
    }

    public static LaunchItem createApp(String packageName, String appName, int delaySeconds) {
        return createApp(packageName, appName, delaySeconds, false);
    }

    public static LaunchItem createApp(String packageName, String appName, int delaySeconds,
                                       boolean recreateTask) {
        LaunchItem item = new LaunchItem(packageName, appName, delaySeconds);
        item.setRecreateTask(recreateTask);
        return item;
    }

    public static LaunchItem createVolume(int volumePercent, int delaySeconds) {
        LaunchItem item = new LaunchItem(TYPE_VOLUME, delaySeconds);
        item.setVolumePercent(volumePercent);
        return item;
    }

    public static LaunchItem createMediaKey(String mediaAction, int delaySeconds) {
        return createMediaKey(mediaAction, MEDIA_TARGET_AUTO_PREVIOUS, "", delaySeconds);
    }

    public static LaunchItem createMediaKey(String mediaAction, String targetPackage,
                                            String targetAppName, int delaySeconds) {
        LaunchItem item = new LaunchItem(TYPE_MEDIA_KEY, delaySeconds);
        item.setMediaAction(mediaAction);
        item.setTargetPackage(targetPackage);
        item.setTargetAppName(targetAppName);
        return item;
    }

    public static LaunchItem createPlaylistSearch(String searchQuery, String targetPackage,
                                                  String targetAppName, int delaySeconds) {
        LaunchItem item = new LaunchItem(TYPE_PLAYLIST_SEARCH, delaySeconds);
        item.setSearchQuery(searchQuery);
        item.setTargetPackage(targetPackage);
        item.setTargetAppName(targetAppName);
        return item;
    }

    private static int clampDelay(int seconds) {
        return Math.max(0, Math.min(300, seconds));
    }

    public String getType() {
        return type == null ? TYPE_APP : type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getPackageName() {
        return packageName == null ? "" : packageName;
    }

    public void setPackageName(String packageName) {
        this.packageName = packageName;
    }

    public String getAppName() {
        return appName == null ? "" : appName;
    }

    public void setAppName(String appName) {
        this.appName = appName;
    }

    public int getDelaySeconds() {
        return delaySeconds;
    }

    public void setDelaySeconds(int delaySeconds) {
        this.delaySeconds = clampDelay(delaySeconds);
    }

    public int getVolumePercent() {
        return volumePercent;
    }

    public void setVolumePercent(int volumePercent) {
        this.volumePercent = Math.max(0, Math.min(100, volumePercent));
    }

    public String getMediaAction() {
        return mediaAction == null ? MEDIA_PLAY : mediaAction;
    }

    public void setMediaAction(String mediaAction) {
        this.mediaAction = mediaAction;
    }

    public String getSearchQuery() {
        return searchQuery == null ? "" : searchQuery;
    }

    public void setSearchQuery(String searchQuery) {
        this.searchQuery = searchQuery == null ? "" : searchQuery;
    }

    public String getTargetPackage() {
        return targetPackage == null ? "" : targetPackage;
    }

    public void setTargetPackage(String targetPackage) {
        this.targetPackage = targetPackage == null ? "" : targetPackage;
    }

    public String getTargetAppName() {
        return targetAppName == null ? "" : targetAppName;
    }

    public void setTargetAppName(String targetAppName) {
        this.targetAppName = targetAppName == null ? "" : targetAppName;
    }

    public boolean isRecreateTask() {
        return recreateTask;
    }

    public void setRecreateTask(boolean recreateTask) {
        this.recreateTask = recreateTask;
    }

    public String getDisplayTitle() {
        switch (getType()) {
            case TYPE_VOLUME:
                return "設定媒體音量：" + volumePercent + "%";
            case TYPE_MEDIA_KEY:
                return "媒體控制：" + getMediaActionLabel(getMediaAction());
            case TYPE_PLAYLIST_SEARCH:
                return "播放搜尋：" + getSearchQuery();
            case TYPE_APP:
            default:
                return getAppName();
        }
    }

    public String getDisplaySubtitle() {
        switch (getType()) {
            case TYPE_VOLUME:
                return "控制動作 • 調整系統媒體音量 (STREAM_MUSIC)";
            case TYPE_MEDIA_KEY:
                if (MEDIA_TARGET_AUTO_PREVIOUS.equals(getTargetPackage())) {
                    return "目標：自動鎖定前一個啟動的 App";
                }
                if (getTargetPackage().isEmpty()) {
                    return "目標：不指定（全域媒體按鍵）";
                }
                String mediaLabel = getTargetAppName().isEmpty() ? getTargetPackage() : getTargetAppName();
                return "目標：" + mediaLabel + " (" + getTargetPackage() + ")";
            case TYPE_PLAYLIST_SEARCH:
                if (getTargetPackage().isEmpty()) {
                    return "指定播放器：系統預設";
                }
                String label = getTargetAppName().isEmpty() ? getTargetPackage() : getTargetAppName();
                return "指定播放器：" + label + " (" + getTargetPackage() + ")";
            case TYPE_APP:
            default:
                if (recreateTask) {
                    return getPackageName() + " • 重建任務模式";
                }
                return getPackageName();
        }
    }

    public static String getMediaActionLabel(String action) {
        if (MEDIA_PAUSE.equals(action)) return "暫停 (Pause)";
        if (MEDIA_NEXT.equals(action)) return "下一首 (Next)";
        if (MEDIA_PREVIOUS.equals(action)) return "上一首 (Previous)";
        return "播放 (Play)";
    }
}
