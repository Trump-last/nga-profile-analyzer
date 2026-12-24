package com.example.ngaprofileanalyzer;

interface NgaPageTransport {
    String BASE_URL = "https://ngabbs.com/";

    interface Callback {
        void onSuccess(String raw);
        void onError(NgaError error);
    }

    void load(String url, NgaError.Stage stage, int page, Callback callback);
    void schedule(Runnable action);
    void scheduleAfter(Runnable action, long delayMillis);
    boolean sessionReady();
    void cancel();
}
