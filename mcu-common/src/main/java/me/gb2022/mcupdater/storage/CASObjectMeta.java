package me.gb2022.mcupdater.storage;

public final class CASObjectMeta {
    private final long length;
    private final String sha1;
    private final String sha512;

    public CASObjectMeta(long length, String sha1, String sha512) {
        this.length = length;
        this.sha1 = sha1;
        this.sha512 = sha512;
    }

    public String getSha1() {
        return sha1;
    }

    public String getSha512() {
        return sha512;
    }

    public long getLength() {
        return length;
    }
}
