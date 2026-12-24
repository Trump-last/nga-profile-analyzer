package com.example.ngaprofileanalyzer;

import android.webkit.WebView;

import java.util.List;

final class WebViewNgaClient {
    private static final String ENDPOINT = NgaPageTransport.BASE_URL + "thread.php";

    interface Callback {
        void onSuccess(NgaClient.History history);
        void onError(NgaError error);
    }

    private final NgaPageTransport transport;
    private final NgaClient.History history = new NgaClient.History();
    private String uid;
    private NgaClient.ProgressListener listener;
    private Callback callback;
    private NgaError.Stage stage;
    private int page;
    private NgaError.Stage retriedStage;
    private int retriedPage = -1;
    private int busyRetries;
    private boolean finished;
    private boolean paused;

    WebViewNgaClient(WebView webView) {
        this(new NgaWebViewTransport(webView));
    }

    WebViewNgaClient(NgaPageTransport transport) {
        this.transport = transport;
    }

    void fetchHistory(String uid, NgaClient.ProgressListener listener, Callback callback) {
        if (finished || callback == null) {
            throw new IllegalStateException("采集器当前不可用");
        }
        if (uid == null || !uid.matches("[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("NGA UID 格式无效");
        }
        this.uid = uid;
        this.listener = listener;
        this.callback = callback;
        if (!transport.sessionReady()) {
            fail(new NgaError(NgaError.Kind.SESSION_NOT_READY, NgaError.Stage.NONE, 0,
                    "NGA 会话尚未完成初始化，请稍后重试或重新登录"));
            return;
        }
        loadPage(NgaError.Stage.TOPICS, 1);
    }

    private void loadPage(NgaError.Stage nextStage, int nextPage) {
        if (finished) {
            return;
        }
        stage = nextStage;
        page = nextPage;
        listener.onProgress("获取用户" + stage.label + "，第 " + page + " 页");
        transport.load(url(uid, stage, page), stage, page, new NgaPageTransport.Callback() {
            @Override
            public void onSuccess(String raw) {
                if (finished) {
                    return;
                }
                try {
                    completePage(NgaClient.parsePage(raw, uid, stage, page));
                } catch (NgaError error) {
                    handlePageError(error);
                } catch (Exception error) {
                    fail(new NgaError(NgaError.Kind.INVALID_RESPONSE, stage, page,
                            "无法解析 NGA 页面内容", error));
                }
            }

            @Override
            public void onError(NgaError error) {
                handlePageError(error);
            }
        });
    }

    private void completePage(List<NgaClient.Entry> entries) {
        resetBusyRetries();
        history.add(stage, entries);
        boolean hasNextPage = !entries.isEmpty() && page < NgaClient.MAX_PAGES
                && history.count(stage) < NgaClient.MAX_ENTRIES_PER_KIND;
        if (hasNextPage) {
            transport.schedule(() -> loadPage(stage, page + 1));
        } else if (stage == NgaError.Stage.TOPICS) {
            transport.schedule(() -> loadPage(NgaError.Stage.REPLIES, 1));
        } else {
            finishHistory();
        }
    }

    private void handlePageError(NgaError error) {
        if (finished) {
            return;
        }
        if (error.kind == NgaError.Kind.SERVER_BUSY) {
            if (retriedStage != stage || retriedPage != page) {
                retriedStage = stage;
                retriedPage = page;
                busyRetries = 0;
            }
            if (busyRetries < NgaRetryPolicy.MAX_SERVER_BUSY_RETRIES) {
                busyRetries++;
                long delay = NgaRetryPolicy.serverBusyDelayMillis(busyRetries);
                listener.onProgress(stage.label + "第 " + page + " 页服务繁忙，" + delay / 1000
                        + " 秒后进行第 " + busyRetries + "/3 次重试");
                transport.scheduleAfter(() -> loadPage(stage, page), delay);
                return;
            }
            pause(error);
            return;
        }
        fail(error);
    }

    private void resetBusyRetries() {
        retriedStage = null;
        retriedPage = -1;
        busyRetries = 0;
    }

    private void pause(NgaError error) {
        if (finished) {
            return;
        }
        finished = true;
        paused = true;
        callback.onError(error);
    }

    boolean resume() {
        if (!paused || callback == null) {
            return false;
        }
        paused = false;
        finished = false;
        resetBusyRetries();
        listener.onProgress("从" + stage.label + "第 " + page + " 页继续");
        loadPage(stage, page);
        return true;
    }

    private void finishHistory() {
        if (history.size() == 0) {
            fail(new NgaError(NgaError.Kind.NO_CONTENT, NgaError.Stage.NONE, 0,
                    "没有获取到该用户的公开主题或回复"));
            return;
        }
        finished = true;
        paused = false;
        Callback completed = callback;
        callback = null;
        completed.onSuccess(history);
    }

    private void fail(NgaError error) {
        if (finished) {
            return;
        }
        finished = true;
        paused = false;
        Callback failed = callback;
        callback = null;
        transport.cancel();
        failed.onError(error);
    }

    void cancel() {
        if (finished && !paused) {
            return;
        }
        finished = true;
        paused = false;
        callback = null;
        transport.cancel();
    }

    private static String url(String uid, NgaError.Stage stage, int page) {
        StringBuilder url = new StringBuilder(ENDPOINT)
                .append("?authorid=").append(uid)
                .append("&page=").append(page)
                .append("&lite=js&noprefix");
        if (stage == NgaError.Stage.REPLIES) {
            url.append("&searchpost=1&fid=0");
        }
        return url.toString();
    }
}
