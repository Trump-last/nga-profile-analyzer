package com.example.ngaprofileanalyzer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class ParticipationCollector {
    private static final int MAX_TOPICS = 10;
    private static final int MAX_PAGES = 3;

    interface Callback {
        void onComplete(ParticipationSummary summary);
        void onError(NgaError error);
    }

    private final NgaPageTransport transport;
    private final String uid;
    private final List<String> topicIds;
    private final NgaClient.ProgressListener listener;
    private final Callback callback;
    private final List<ParticipationSummary.TopicResult> results = new ArrayList<>();
    private final Set<String> nonMainReplyIds = new LinkedHashSet<>();
    private int topicIndex;
    private int page;
    private int busyRetries;
    private boolean finished;
    private boolean paused;
    private boolean mainSeen;
    private String topicBody;
    private boolean topicBodyTruncated;

    ParticipationCollector(NgaPageTransport transport, String uid, NgaClient.History history,
                           NgaClient.ProgressListener listener, Callback callback) {
        this.transport = transport;
        this.uid = uid;
        this.listener = listener;
        this.callback = callback;
        topicIds = topicIds(history);
    }

    void start() {
        if (finished) {
            return;
        }
        if (topicIds.isEmpty()) {
            complete();
            return;
        }
        topicIndex = 0;
        loadTopic();
    }

    private void loadTopic() {
        page = 1;
        busyRetries = 0;
        nonMainReplyIds.clear();
        mainSeen = false;
        topicBody = null;
        topicBodyTruncated = false;
        loadPage();
    }

    private void loadPage() {
        if (finished) {
            return;
        }
        String tid = topicIds.get(topicIndex);
        listener.onProgress("核验作者持续参与，主题 " + (topicIndex + 1) + "/" + topicIds.size()
                + "，第 " + page + " 页");
        transport.load(url(tid, uid, page), NgaError.Stage.PARTICIPATION, page,
                new NgaPageTransport.Callback() {
                    @Override
                    public void onSuccess(String raw) {
                        try {
                            accept(NgaThreadParser.parse(raw, uid, tid, page));
                        } catch (NgaError error) {
                            handleError(error);
                        }
                    }

                    @Override
                    public void onError(NgaError error) {
                        handleError(error);
                    }
                });
    }

    private void accept(NgaThreadParser.Page result) {
        if (finished) {
            return;
        }
        busyRetries = 0;
        mainSeen |= result.mainSeen;
        for (NgaThreadParser.Floor floor : result.floors) {
            if (floor.lou > 0) {
                nonMainReplyIds.add(floor.pid);
            } else if (floor.lou == 0 && topicBody == null && !floor.content.isEmpty()) {
                topicBody = floor.content;
                topicBodyTruncated = floor.contentTruncated;
            }
        }
        if (nonMainReplyIds.size() >= 2) {
            finishTopic(ParticipationSummary.Status.PARTICIPATED);
            return;
        }
        if (!result.paginationKnown()) {
            finishTopic(ParticipationSummary.Status.UNKNOWN);
            return;
        }
        if (result.hasNext()) {
            if (page < MAX_PAGES) {
                page++;
                transport.schedule(this::loadPage);
            } else {
                finishTopic(ParticipationSummary.Status.UNKNOWN);
            }
            return;
        }
        finishTopic(result.complete() && mainSeen
                ? ParticipationSummary.Status.NOT_PARTICIPATED : ParticipationSummary.Status.UNKNOWN);
    }

    private void handleError(NgaError error) {
        if (finished) {
            return;
        }
        if (error.isLocalParticipationFailure()) {
            finishTopic(ParticipationSummary.Status.UNKNOWN);
            return;
        }
        if (error.kind == NgaError.Kind.SERVER_BUSY) {
            if (busyRetries < NgaRetryPolicy.MAX_SERVER_BUSY_RETRIES) {
                busyRetries++;
                long delay = NgaRetryPolicy.serverBusyDelayMillis(busyRetries);
                listener.onProgress("参与详情第 " + page + " 页服务繁忙，" + delay / 1000
                        + " 秒后进行第 " + busyRetries + "/3 次重试");
                transport.scheduleAfter(this::loadPage, delay);
                return;
            }
            pause(error);
            return;
        }
        finished = true;
        paused = false;
        callback.onError(error);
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
        if (!paused) {
            return false;
        }
        paused = false;
        finished = false;
        busyRetries = 0;
        listener.onProgress("从参与详情第 " + page + " 页继续");
        loadPage();
        return true;
    }

    private void finishTopic(ParticipationSummary.Status status) {
        results.add(new ParticipationSummary.TopicResult(topicIds.get(topicIndex), status,
                nonMainReplyIds.size(), topicBody, topicBodyTruncated));
        topicIndex++;
        if (topicIndex < topicIds.size()) {
            transport.schedule(this::loadTopic);
        } else {
            complete();
        }
    }

    private void complete() {
        if (finished) {
            return;
        }
        finished = true;
        paused = false;
        callback.onComplete(new ParticipationSummary(results));
    }

    void cancel() {
        finished = true;
        paused = false;
    }

    private static List<String> topicIds(NgaClient.History history) {
        List<String> result = new ArrayList<>();
        for (NgaClient.Entry entry : history.topicsSnapshot()) {
            if (entry.tid.matches("[1-9][0-9]{0,18}")) {
                result.add(entry.tid);
                if (result.size() == MAX_TOPICS) {
                    break;
                }
            }
        }
        return result;
    }

    private static String url(String tid, String uid, int page) {
        return NgaPageTransport.BASE_URL + "read.php?tid=" + tid + "&authorid=" + uid
                + "&page=" + page + "&__output=8&noprefix&v2";
    }
}
