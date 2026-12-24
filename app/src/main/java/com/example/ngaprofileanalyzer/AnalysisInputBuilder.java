package com.example.ngaprofileanalyzer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

final class AnalysisInputBuilder {
    private static final int SAMPLE_BUDGET_CHARS = 45_000;

    static final class Payload {
        final JSONObject json;
        final int collectedTopicCount;
        final int collectedReplyCount;
        final int modelTopicCount;
        final int modelReplyCount;

        Payload(JSONObject json, int collectedTopicCount, int collectedReplyCount,
                int modelTopicCount, int modelReplyCount) {
            this.json = json;
            this.collectedTopicCount = collectedTopicCount;
            this.collectedReplyCount = collectedReplyCount;
            this.modelTopicCount = modelTopicCount;
            this.modelReplyCount = modelReplyCount;
        }

        int collectedCount() {
            return collectedTopicCount + collectedReplyCount;
        }

        int modelCount() {
            return modelTopicCount + modelReplyCount;
        }
    }

    private AnalysisInputBuilder() {
    }

    static Payload build(UserProfile profile, NgaClient.History history, ParticipationSummary participation,
                         long nowMillis) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("uid", profile.uid);
        root.put("ordering", "每组按时间从新到旧");
        root.put("profile", profile.toJson());
        root.put("account_metrics", ProfileMetrics.account(profile, history, nowMillis));
        JSONObject recent = ProfileMetrics.recent(history);
        root.put("recent_metrics", recent);
        root.put("participation", participation == null ? ProfileMetrics.unavailable() : participation.toJson());

        List<NgaClient.Entry> topics = history.topicsSnapshot();
        List<NgaClient.Entry> replies = history.repliesSnapshot();
        int remaining = SAMPLE_BUDGET_CHARS;
        JSONArray topicArray = new JSONArray();
        for (NgaClient.Entry entry : topics) {
            JSONObject object = entry.toJson(false);
            addTopicBody(object, participation == null ? null : participation.topic(entry.tid));
            int length = object.toString().length();
            if (length > remaining) {
                break;
            }
            topicArray.put(object);
            remaining -= length;
        }
        JSONArray replyArray = new JSONArray();
        for (NgaClient.Entry entry : replies) {
            JSONObject object = entry.toJson(true);
            int length = object.toString().length();
            if (length > remaining) {
                break;
            }
            replyArray.put(object);
            remaining -= length;
        }
        root.put("topic_count", topicArray.length());
        root.put("reply_count", replyArray.length());
        root.put("topics", topicArray);
        root.put("replies", replyArray);

        JSONObject coverage = recent.getJSONObject("coverage");
        addBodyCoverage(coverage, participation);
        coverage.put("model_topic_count", topicArray.length());
        coverage.put("model_reply_count", replyArray.length());
        coverage.put("model_sample_count", topicArray.length() + replyArray.length());
        coverage.put("model_input_truncated", topicArray.length() < topics.size()
                || replyArray.length() < replies.size());
        coverage.put("sample_character_budget", SAMPLE_BUDGET_CHARS);
        return new Payload(root, topics.size(), replies.size(), topicArray.length(), replyArray.length());
    }

    private static void addTopicBody(JSONObject object, ParticipationSummary.TopicResult topic)
            throws JSONException {
        if (topic == null) {
            object.put("content_status", "not_collected");
            return;
        }
        if (topic.body == null || topic.body.isEmpty()) {
            object.put("content_status", "unavailable");
            return;
        }
        object.put("content_status", "available");
        object.put("content", topic.body);
        object.put("content_truncated", topic.bodyTruncated);
    }

    private static void addBodyCoverage(JSONObject coverage, ParticipationSummary participation)
            throws JSONException {
        int candidates = participation == null ? 0 : participation.results.size();
        int available = 0;
        int truncated = 0;
        if (participation != null) {
            for (ParticipationSummary.TopicResult topic : participation.results) {
                if (topic.body != null && !topic.body.isEmpty()) {
                    available++;
                    if (topic.bodyTruncated) {
                        truncated++;
                    }
                }
            }
        }
        coverage.put("topic_body_candidate_count", candidates);
        coverage.put("topic_body_available_count", available);
        coverage.put("topic_body_truncated_count", truncated);
        coverage.put("topic_body_unavailable_count", candidates - available);
        coverage.put("topic_body_character_limit", NgaThreadParser.MAX_TOPIC_BODY_CHARS);
        coverage.put("topic_body_scope", "按时间最新的最多10个具有有效主题ID的采样主题");
    }
}
