package com.github.giannigr.racmc.presentation.client.gold;

/** Local acknowledgement and a bounded connection-local stage replay watermark. */
final class Rac1GoldBoltPlayback {
    private static final long BANNER_NANOS = 2_000_000_000L;
    private long stageToken;
    private long bannerAt;
    private boolean banner;

    boolean acceptStage(long token) {
        if (token <= stageToken) return false;
        stageToken = token;
        return true;
    }

    void endStage(long token) {
        stageToken = Math.max(stageToken, token);
    }

    void showBanner(long now) {
        banner = true;
        bannerAt = now;
    }

    boolean banner(long now) {
        return banner && now - bannerAt >= 0 && now - bannerAt < BANNER_NANOS;
    }

    void clearBanner() {
        banner = false;
    }

    void disconnect() {
        clearBanner();
        stageToken = 0;
    }
}
