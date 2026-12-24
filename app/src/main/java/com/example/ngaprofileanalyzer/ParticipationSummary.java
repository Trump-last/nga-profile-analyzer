package com.example.ngaprofileanalyzer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class ParticipationSummary {
    enum Status { PARTICIPATED, NOT_PARTICIPATED, UNKNOWN }

    static final class TopicResult {
        final String tid;
        final Status status;
        final int observedNonMainReplyCount;
        final String body;
        final boolean bodyTruncated;

        TopicResult(String tid, Status status, int observedNonMainReplyCount,
                    String body, boolean bodyTruncated) {
            this.tid = tid;
            this.status = status;
            this.observedNonMainReplyCount = observedNonMainReplyCount;
            this.body = body;
            this.bodyTruncated = bodyTruncated;
        }
    }

    final List<TopicResult> results;
    final int participated;
    final int notParticipated;
    final int unknown;

    ParticipationSummary(List<TopicResult> results) {
        this.results = Collections.unmodifiableList(new ArrayList<>(results));
        int participated = 0;
        int notParticipated = 0;
        int unknown = 0;
        for (TopicResult result : results) {
            if (result.status == Status.PARTICIPATED) {
                participated++;
            } else if (result.status == Status.NOT_PARTICIPATED) {
                notParticipated++;
            } else {
                unknown++;
            }
        }
        this.participated = participated;
        this.notParticipated = notParticipated;
        this.unknown = unknown;
    }

    int verifiedCount() {
        return participated + notParticipated;
    }

    Double rate() {
        return verifiedCount() == 0 ? null : participated / (double) verifiedCount();
    }

    TopicResult topic(String tid) {
        for (TopicResult result : results) {
            if (result.tid.equals(tid)) {
                return result;
            }
        }
        return null;
    }

    JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("rate", rate() == null ? ProfileMetrics.unavailable() : UserProfile.optional(rate()));
        object.put("participated_count", participated);
        object.put("not_participated_count", notParticipated);
        object.put("unknown_count", unknown);
        object.put("verified_topic_count", verifiedCount());
        object.put("candidate_topic_count", results.size());
        object.put("definition", "具有至少两条不同非主楼回复的主题数 / 已完成持续参与核验主题数；未知不进入分母");
        JSONArray items = new JSONArray();
        for (TopicResult result : results) {
            items.put(new JSONObject().put("tid", result.tid).put("status", result.status.name())
                    .put("observed_non_main_reply_count", result.observedNonMainReplyCount));
        }
        object.put("topics", items);
        return object;
    }

    String toDisplayText() {
        Double rate = rate();
        if (rate == null) {
            return "持续参与率：不可计算（已核验 0，未知 " + unknown + "）";
        }
        return "持续参与率：" + String.format(Locale.US, "%.2f%%", rate * 100)
                + "（" + participated + "/" + verifiedCount() + "，未知 " + unknown + "）";
    }
}
