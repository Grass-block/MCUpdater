package me.gb2022.mcupdater.client.ui;

public interface TaskListener {
    void setProgress(int progress);

    void setProgressTitle(String title);

    void setUnsureProgress(String unsureProgress);
}
