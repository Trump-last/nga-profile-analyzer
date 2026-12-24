package com.example.ngaprofileanalyzer;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ProfileMetrics {
    private ProfileMetrics() {
    }

    static JSONObject account(UserProfile profile, NgaClient.History history,
                              long nowMillis) throws JSONException {
        JSONObject result = new JSONObject();
        Long age = null;
        if (profile.registerDate != null) {
            if (profile.registerDate > nowMillis / 1000 || profile.registerDate > Long.MAX_VALUE / 1000) {
                result.put("account_age_days", unavailable());
            } else {
                age = Math.max(1, localDay(nowMillis) - localDay(profile.registerDate * 1000) + 1);
                result.put("account_age_days", UserProfile.optional(age));
            }
        } else {
            result.put("account_age_days", UserProfile.optional(null));
        }
        List<NgaClient.Entry> topics = history.topicsSnapshot();
        int topicCount = recentSevenDayCount(topics, nowMillis);
        int replyCount = recentSevenDayCount(history.repliesSnapshot(), nowMillis);
        TopicPeak topicPeak = recentSevenDayTopicPeak(topics, nowMillis);
        int denominator = age == null ? 0 : (int) Math.min(7, age);
        result.put("recent_7d_topic_count", topicCount);
        result.put("recent_7d_topic_peak_count", topicPeak.count);
        result.put("recent_7d_topic_peak_date", UserProfile.optional(topicPeak.date));
        result.put("recent_7d_reply_count", replyCount);
        result.put("recent_7d_replies_per_day", denominator == 0 ? unavailable()
                : UserProfile.optional(replyCount / (double) denominator));
        result.put("recent_7d_denominator_days", denominator);
        result.put("recent_7d_scope", "可见采集样本；主题取单日峰值，回复日均包含零发言日期，不代表完整历史保证");
        result.put("likes_per_post_definition", "用户资料累计获赞数（more_info type=8）/ 用户资料 posts 总帖子数；不使用采样数量");
        if (profile.likeCount == null || profile.postCount == null) {
            result.put("likes_per_post", UserProfile.optional(null));
        } else if (profile.postCount == 0) {
            result.put("likes_per_post", unavailable());
        } else {
            result.put("likes_per_post", UserProfile.optional(profile.likeCount / (double) profile.postCount));
        }
        return result;
    }

    private static int recentSevenDayCount(List<NgaClient.Entry> entries, long nowMillis) {
        long today = localDay(nowMillis);
        long firstDay = today - 6;
        int count = 0;
        for (NgaClient.Entry entry : entries) {
            if (entry.postDate < 0 || entry.postDate > Long.MAX_VALUE / 1000) {
                continue;
            }
            long day = localDay(entry.postDate * 1000);
            if (day >= firstDay && day <= today) {
                count++;
            }
        }
        return count;
    }

    private static TopicPeak recentSevenDayTopicPeak(List<NgaClient.Entry> entries, long nowMillis) {
        long today = localDay(nowMillis);
        long firstDay = today - 6;
        Map<String, Integer> counts = new HashMap<>();
        for (NgaClient.Entry entry : entries) {
            if (entry.postDate < 0 || entry.postDate > Long.MAX_VALUE / 1000) {
                continue;
            }
            long day = localDay(entry.postDate * 1000);
            if (day >= firstDay && day <= today) {
                counts.put(entry.date, counts.containsKey(entry.date) ? counts.get(entry.date) + 1 : 1);
            }
        }
        int max = 0;
        String peakDate = null;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > max || (entry.getValue() == max && peakDate != null
                    && entry.getKey().compareTo(peakDate) > 0)) {
                max = entry.getValue();
                peakDate = entry.getKey();
            }
        }
        return new TopicPeak(max, peakDate);
    }

    private static final class TopicPeak {
        final int count;
        final String date;

        TopicPeak(int count, String date) {
            this.count = count;
            this.date = date;
        }
    }

    static JSONObject recent(NgaClient.History history) throws JSONException {
        List<NgaClient.Entry> topics = history.topicsSnapshot();
        List<NgaClient.Entry> replies = history.repliesSnapshot();
        List<NgaClient.Entry> all = new ArrayList<>(topics.size() + replies.size());
        all.addAll(topics);
        all.addAll(replies);
        JSONObject result = new JSONObject();
        result.put("collected_topic_count", topics.size());
        result.put("collected_reply_count", replies.size());
        result.put("collected_sample_count", all.size());
        result.put("sample_topic_ratio", all.isEmpty() ? unavailable()
                : UserProfile.optional(topics.size() / (double) all.size()));
        result.put("topic_time", timeMetrics(topics));
        result.put("reply_time", timeMetrics(replies));
        result.put("boards", boardMetrics(all));
        result.put("topic_title_average_chars", averageLength(topics, false));
        result.put("reply_average_chars", averageLength(replies, true));
        JSONObject coverage = new JSONObject();
        coverage.put("topic_limit_reached", topics.size() >= NgaClient.MAX_ENTRIES_PER_KIND);
        coverage.put("reply_limit_reached", replies.size() >= NgaClient.MAX_ENTRIES_PER_KIND);
        coverage.put("reply_body_character_limit", NgaClient.MAX_BODY_CHARS);
        coverage.put("truncated_reply_count", history.truncatedReplyCount());
        coverage.put("text_metrics_scope", "清洗后且按现有限长处理的采集样本");
        result.put("coverage", coverage);
        return result;
    }

    private static JSONObject timeMetrics(List<NgaClient.Entry> entries) throws JSONException {
        Map<String, Integer> days = new HashMap<>();
        Long earliest = null;
        Long latest = null;
        int undated = 0;
        for (NgaClient.Entry entry : entries) {
            if (entry.postDate < 0) {
                undated++;
                continue;
            }
            days.put(entry.date, days.containsKey(entry.date) ? days.get(entry.date) + 1 : 1);
            earliest = earliest == null ? entry.postDate : Math.min(earliest, entry.postDate);
            latest = latest == null ? entry.postDate : Math.max(latest, entry.postDate);
        }
        int dated = entries.size() - undated;
        int max = 0;
        for (int count : days.values()) {
            max = Math.max(max, count);
        }
        JSONObject result = new JSONObject();
        result.put("start_date", earliest == null ? UserProfile.optional(null)
                : UserProfile.optional(formatDay(earliest)));
        result.put("end_date", latest == null ? UserProfile.optional(null)
                : UserProfile.optional(formatDay(latest)));
        result.put("active_day_count", days.size());
        result.put("undated_sample_count", undated);
        result.put("posts_per_active_day", days.isEmpty() ? unavailable()
                : UserProfile.optional(dated / (double) days.size()));
        result.put("max_posts_in_one_day", max);
        return result;
    }

    private static JSONObject boardMetrics(List<NgaClient.Entry> entries) throws JSONException {
        Map<String, Integer> counts = new HashMap<>();
        for (NgaClient.Entry entry : entries) {
            if (!entry.board.trim().isEmpty()) {
                String board = entry.board.trim();
                counts.put(board, counts.containsKey(board) ? counts.get(board) + 1 : 1);
            }
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        Collections.sort(sorted, (left, right) -> {
            int byValue = Integer.compare(right.getValue(), left.getValue());
            return byValue != 0 ? byValue : left.getKey().compareTo(right.getKey());
        });
        JSONObject distribution = new JSONObject();
        for (Map.Entry<String, Integer> entry : sorted) {
            distribution.put(entry.getKey(), entry.getValue());
        }
        JSONObject result = new JSONObject();
        result.put("distribution", distribution);
        result.put("distinct_board_count", counts.size());
        result.put("top_board", sorted.isEmpty() ? UserProfile.optional(null)
                : UserProfile.optional(sorted.get(0).getKey()));
        result.put("top_board_ratio", sorted.isEmpty() ? unavailable()
                : UserProfile.optional(sorted.get(0).getValue() / (double) entries.size()));
        return result;
    }

    private static JSONObject averageLength(List<NgaClient.Entry> entries, boolean body) throws JSONException {
        long total = 0;
        int count = 0;
        for (NgaClient.Entry entry : entries) {
            String text = body ? entry.body : entry.title;
            if (!text.isEmpty()) {
                total += text.length();
                count++;
            }
        }
        return count == 0 ? unavailable() : UserProfile.optional(total / (double) count);
    }

    private static long localDay(long millis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(millis);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return Math.round(calendar.getTimeInMillis() / 86_400_000.0);
    }

    private static String formatDay(long timestamp) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(timestamp * 1000));
    }

    static JSONObject unavailable() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("status", "unavailable");
        return object;
    }
}
