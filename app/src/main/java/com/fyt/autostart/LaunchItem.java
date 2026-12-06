package com.fyt.autostart;

public class LaunchItem {
    private String packageName;
    private String appName;
    private int delaySeconds;

    public LaunchItem(String packageName, String appName, int delaySeconds) {
        this.packageName = packageName;
        this.appName = appName;
        this.delaySeconds = Math.max(0, delaySeconds);
    }

    public String getPackageName() {
        return packageName;
    }

    public void setPackageName(String packageName) {
        this.packageName = packageName;
    }

    public String getAppName() {
        return appName;
    }

    public void setAppName(String appName) {
        this.appName = appName;
    }

    public int getDelaySeconds() {
        return delaySeconds;
    }

    public void setDelaySeconds(int delaySeconds) {
        this.delaySeconds = Math.max(0, Math.min(300, delaySeconds));
    }
}
