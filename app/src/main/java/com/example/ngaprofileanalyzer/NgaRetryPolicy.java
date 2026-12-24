package com.example.ngaprofileanalyzer;

final class NgaRetryPolicy {
    static final int MAX_SERVER_BUSY_RETRIES = 3;
    private static final long[] SERVER_BUSY_DELAYS = {2000, 5000, 10000};

    private NgaRetryPolicy() {
    }

    static long serverBusyDelayMillis(int retryNumber) {
        if (retryNumber < 1 || retryNumber > MAX_SERVER_BUSY_RETRIES) {
            throw new IllegalArgumentException("服务器忙重试次数无效");
        }
        return SERVER_BUSY_DELAYS[retryNumber - 1];
    }
}
