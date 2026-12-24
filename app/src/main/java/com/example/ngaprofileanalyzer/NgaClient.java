package com.example.ngaprofileanalyzer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class NgaClient {
    static final String ENDPOINT = "https://bbs.nga.cn/thread.php";
    static final int MAX_PAGES = 3;
    static final int MAX_ENTRIES_PER_KIND = 60;
    private static final int MAX_PAGE_BYTES = 512 * 1024;
    static final int MAX_BODY_CHARS = 400;

    interface ProgressListener {
        void onProgress(String message);
    }

    static final class Entry {
        final String title;
        final String board;
        final String date;
        final String body;
        final String tid;
        final long postDate;
        final boolean bodyTruncated;

        Entry(String title, String board, String date, String body, String tid,
              long postDate, boolean bodyTruncated) {
            this.title = title;
            this.board = board;
            this.date = date;
            this.body = body;
            this.tid = tid;
            this.postDate = postDate;
            this.bodyTruncated = bodyTruncated;
        }

        JSONObject toJson(boolean reply) throws JSONException {
            JSONObject object = new JSONObject();
            object.put("title", title);
            object.put("board", board);
            object.put("date", date);
            if (postDate >= 0) {
                object.put("timestamp", postDate);
            }
            if (!tid.isEmpty()) {
                object.put("tid", tid);
            }
            if (reply) {
                object.put("content", body);
                object.put("content_truncated", bodyTruncated);
            }
            return object;
        }

        String signature() {
            return title + '\u0000' + postDate + '\u0000' + body + '\u0000' + tid;
        }
    }

    static final class History {
        private final List<Entry> topics = new ArrayList<>();
        private final List<Entry> replies = new ArrayList<>();
        private final Set<String> topicKeys = new LinkedHashSet<>();
        private final Set<String> replyKeys = new LinkedHashSet<>();

        int size() {
            return topics.size() + replies.size();
        }

        int count(NgaError.Stage stage) {
            return stage == NgaError.Stage.TOPICS ? topics.size() : replies.size();
        }

        List<Entry> topicsSnapshot() {
            return Collections.unmodifiableList(new ArrayList<>(topics));
        }

        List<Entry> repliesSnapshot() {
            return Collections.unmodifiableList(new ArrayList<>(replies));
        }

        int truncatedReplyCount() {
            int count = 0;
            for (Entry reply : replies) {
                if (reply.bodyTruncated) {
                    count++;
                }
            }
            return count;
        }

        void add(NgaError.Stage stage, List<Entry> entries) {
            if (stage == NgaError.Stage.TOPICS) {
                addAll(topics, topicKeys, entries, MAX_ENTRIES_PER_KIND);
            } else if (stage == NgaError.Stage.REPLIES) {
                addAll(replies, replyKeys, entries, MAX_ENTRIES_PER_KIND);
            }
        }

        String toPromptJson(String uid) throws JSONException {
            JSONObject root = new JSONObject();
            root.put("uid", uid);
            root.put("ordering", "每组按时间从新到旧");
            JSONArray topicArray = entriesJson(topics, false);
            JSONArray replyArray = entriesJson(replies, true);
            root.put("topic_count", topicArray.length());
            root.put("reply_count", replyArray.length());
            root.put("topics", topicArray);
            root.put("replies", replyArray);
            return root.toString(2);
        }

        private static JSONArray entriesJson(List<Entry> entries, boolean reply) throws JSONException {
            JSONArray array = new JSONArray();
            int budget = 45_000;
            for (Entry entry : entries) {
                JSONObject object = entry.toJson(reply);
                int length = object.toString().length();
                if (length > budget) {
                    break;
                }
                array.put(object);
                budget -= length;
            }
            return array;
        }
    }

    private final String cookie;
    private final String userAgent;
    private final String endpoint;

    NgaClient(String cookie, String userAgent) {
        this(cookie, userAgent, ENDPOINT);
    }

    NgaClient(String cookie, String userAgent, String endpoint) {
        if (userAgent == null || userAgent.trim().isEmpty()) {
            throw new IllegalArgumentException("NGA User-Agent 不能为空");
        }
        if (endpoint == null || endpoint.trim().isEmpty()) {
            throw new IllegalArgumentException("NGA 地址不能为空");
        }
        this.cookie = cookie == null ? "" : cookie;
        this.userAgent = userAgent.trim();
        this.endpoint = endpoint;
    }

    History fetchHistory(String uid, ProgressListener listener) throws NgaError {
        History history = new History();
        for (int page = 1; page <= MAX_PAGES && history.topics.size() < MAX_ENTRIES_PER_KIND; page++) {
            listener.onProgress("获取用户主题，第 " + page + " 页");
            List<Entry> entries = fetchPage(uid, NgaError.Stage.TOPICS, page);
            addAll(history.topics, history.topicKeys, entries, MAX_ENTRIES_PER_KIND);
            if (entries.isEmpty()) {
                break;
            }
            pauseBetweenRequests(NgaError.Stage.TOPICS, page);
        }
        for (int page = 1; page <= MAX_PAGES && history.replies.size() < MAX_ENTRIES_PER_KIND; page++) {
            listener.onProgress("获取用户回复，第 " + page + " 页");
            List<Entry> entries = fetchPage(uid, NgaError.Stage.REPLIES, page);
            addAll(history.replies, history.replyKeys, entries, MAX_ENTRIES_PER_KIND);
            if (entries.isEmpty()) {
                break;
            }
            pauseBetweenRequests(NgaError.Stage.REPLIES, page);
        }
        if (history.size() == 0) {
            throw new NgaError(NgaError.Kind.NO_CONTENT, NgaError.Stage.NONE, 0,
                    "没有获取到该用户的公开主题或回复");
        }
        return history;
    }

    private static void addAll(List<Entry> target, Set<String> keys, List<Entry> source, int limit) {
        for (Entry entry : source) {
            if (target.size() >= limit) {
                return;
            }
            if (keys.add(entry.signature())) {
                target.add(entry);
            }
        }
    }

    private List<Entry> fetchPage(String uid, NgaError.Stage stage, int page) throws NgaError {
        boolean replies = stage == NgaError.Stage.REPLIES;
        StringBuilder url = new StringBuilder(endpoint)
                .append("?authorid=").append(uid)
                .append("&page=").append(page)
                .append("&lite=js&noprefix");
        if (replies) {
            url.append("&searchpost=1&fid=0");
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("X-User-Agent", "Nga_Official");
        headers.put("User-Agent", userAgent);
        headers.put("Accept", "*/*");
        if (!cookie.isEmpty()) {
            headers.put("Cookie", cookie);
        }
        final Http.Response response;
        try {
            response = Http.get(url.toString(), headers, MAX_PAGE_BYTES);
        } catch (IOException error) {
            throw new NgaError(NgaError.Kind.NETWORK, stage, page,
                    "NGA 网络请求失败，请检查网络后重试", error);
        }
        Integer retryAfter = retryAfterSeconds(response.header("Retry-After"));
        if (response.status < 200 || response.status >= 300) {
            throw NgaError.fromHttp(stage, page, response.status, retryAfter);
        }
        return parsePage(response.text(Charset.forName("GBK")), uid, stage, page);
    }

    static List<Entry> parsePage(String raw, String uid, NgaError.Stage stage, int page) throws NgaError {
        boolean replies = stage == NgaError.Stage.REPLIES;
        raw = raw == null ? "" : raw.trim();
        boolean structured = raw.startsWith("{") || raw.startsWith("window.script_muti_get_var_store=");
        if (raw.startsWith("<") || (!structured && raw.contains("你必须登录"))) {
            if (raw.contains("你必须登录")) {
                throw new NgaError(NgaError.Kind.AUTHENTICATION, stage, page,
                        "NGA 登录已失效，请重新登录");
            }
            throw new NgaError(NgaError.Kind.ACCESS_DENIED, stage, page,
                    "NGA 返回了访问提示，请稍后重试");
        }
        if (raw.startsWith("window.script_muti_get_var_store=")) {
            raw = raw.substring("window.script_muti_get_var_store=".length()).trim();
        }
        if (raw.endsWith(";")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject data = root.optJSONObject("data");
            String accessMessage = accessMessage(root, data);
            if (accessMessage.contains("没有符合条件的结果")) {
                return Collections.emptyList();
            }
            if (accessMessage.contains("你必须登录") || accessMessage.contains("需要登录")
                    || accessMessage.contains("登录后才能") || accessMessage.contains("登录已失效")) {
                throw new NgaError(NgaError.Kind.AUTHENTICATION, stage, page,
                        "NGA 登录已失效，请重新登录");
            }
            if (accessMessage.contains("服务器忙") || accessMessage.contains("服务繁忙")
                    || accessMessage.contains("服务器繁忙")) {
                throw new NgaError(NgaError.Kind.SERVER_BUSY, stage, page,
                        "NGA 服务繁忙，请稍后重试");
            }
            if (data == null || data.has("__MESSAGE") || root.has("error")) {
                throw new NgaError(NgaError.Kind.ACCESS_DENIED, stage, page,
                        "NGA 暂时无法提供该用户内容");
            }
            Object rowsObject = data.opt("__T");
            int rowCount = data.optInt("__T__ROWS", -1);
            if (rowCount < 0 || (!(rowsObject instanceof JSONObject) && !(rowsObject instanceof JSONArray))) {
                if (rowCount == 0) {
                    return Collections.emptyList();
                }
                throw new NgaError(NgaError.Kind.INVALID_RESPONSE, stage, page, "NGA 返回格式异常");
            }
            List<JSONObject> rows = rows(rowsObject);
            List<Entry> result = new ArrayList<>();
            for (JSONObject row : rows) {
                if (row == null || unavailable(row)) {
                    continue;
                }
                JSONObject author = replies ? row.optJSONObject("__P") : row;
                if (author == null || unavailable(author)) {
                    continue;
                }
                if (!uid.equals(scalar(author.opt("authorid")))) {
                    throw new NgaError(NgaError.Kind.UID_MISMATCH, stage, page,
                            "NGA 返回的用户数据与目标 UID 不匹配");
                }
                String title = clean(row.optString("subject"), 200);
                if (title.isEmpty()) {
                    continue;
                }
                String fullBody = replies ? clean(author.optString("content")) : "";
                if (replies && fullBody.isEmpty()) {
                    continue;
                }
                boolean bodyTruncated = fullBody.length() > MAX_BODY_CHARS;
                String body = replies ? truncate(fullBody, MAX_BODY_CHARS) : "";
                String tid = replies ? "" : scalar(row.opt("tid"));
                long postDate = timestamp(author.opt("postdate"));
                result.add(new Entry(title, board(row), date(postDate), body, tid, postDate, bodyTruncated));
                if (result.size() == 20) {
                    break;
                }
            }
            return result;
        } catch (JSONException error) {
            throw new NgaError(NgaError.Kind.INVALID_RESPONSE, stage, page,
                    "NGA 返回格式异常", error);
        }
    }

    static Integer retryAfterSeconds(String value) {
        if (value == null || !value.trim().matches("[0-9]{1,9}")) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String accessMessage(JSONObject root, JSONObject data) {
        StringBuilder value = new StringBuilder();
        if (root.has("error")) {
            value.append(root.opt("error"));
        }
        if (data != null && data.has("__MESSAGE")) {
            value.append(data.opt("__MESSAGE"));
        }
        return value.toString();
    }

    private static List<JSONObject> rows(Object rowsObject) {
        List<JSONObject> rows = new ArrayList<>();
        if (rowsObject instanceof JSONArray) {
            JSONArray array = (JSONArray) rowsObject;
            for (int index = 0; index < array.length(); index++) {
                rows.add(array.optJSONObject(index));
            }
            return rows;
        }
        JSONObject object = (JSONObject) rowsObject;
        List<String> keys = new ArrayList<>();
        for (Iterator<String> iterator = object.keys(); iterator.hasNext(); ) {
            String key = iterator.next();
            if (key.matches("[0-9]{1,6}")) {
                keys.add(key);
            }
        }
        Collections.sort(keys, (left, right) -> Integer.compare(Integer.parseInt(left), Integer.parseInt(right)));
        for (String key : keys) {
            rows.add(object.optJSONObject(key));
        }
        return rows;
    }

    private static boolean unavailable(JSONObject object) {
        for (String key : new String[]{"denied", "error"}) {
            Object value = object.opt(key);
            if (value instanceof String && !((String) value).trim().isEmpty()) {
                return true;
            }
        }
        for (String key : new String[]{"subject", "content"}) {
            String value = object.optString(key, "");
            if (value.contains("帖子发布或回复时间超过限制")
                    || value.contains("帐号权限不足") || value.contains("账号权限不足")) {
                return true;
            }
        }
        return false;
    }

    private static String board(JSONObject row) {
        JSONObject parent = row.optJSONObject("parent");
        if (parent == null) {
            Object value = row.opt("parent");
            if (value instanceof String && ((String) value).startsWith("{")) {
                try {
                    parent = new JSONObject((String) value);
                } catch (JSONException ignored) {
                    parent = null;
                }
            }
        }
        String name = parent == null ? "" : parent.optString("2");
        return name.isEmpty() ? "版面 " + row.optString("fid") : clean(name, 80);
    }

    private static long timestamp(Object value) {
        String raw = scalar(value);
        if (!raw.matches("[0-9]{1,11}")) {
            return -1;
        }
        try {
            long timestamp = Long.parseLong(raw);
            return timestamp > Long.MAX_VALUE / 1000 ? -1 : timestamp;
        } catch (NumberFormatException error) {
            return -1;
        }
    }

    private static String date(long timestamp) {
        if (timestamp < 0) {
            return "日期未提供";
        }
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new Date(timestamp * 1000));
    }

    private static String scalar(Object value) {
        return value == null || value == JSONObject.NULL ? "" : String.valueOf(value);
    }

    private static String clean(String value, int maxChars) {
        return truncate(clean(value), maxChars);
    }

    static String truncate(String value, int maxChars) {
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }

    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        for (int count = 0; count < 5; count++) {
            String cleaned = text.replaceAll("(?is)\\[quote\\].*?\\[/quote\\]", " ");
            if (cleaned.equals(text)) {
                break;
            }
            text = cleaned;
        }
        text = text.replaceAll("(?is)\\[b\\]\\s*Reply to.*?\\[/b\\]", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?is)\\[/?[a-z][a-z0-9]*(?:=[^\\]]*)?\\]", "")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replaceAll("[\\t\\x0B\\f\\r ]+", " ")
                .replaceAll(" *\\n *", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
        return text;
    }

    private static void pauseBetweenRequests(NgaError.Stage stage, int page) throws NgaError {
        try {
            Thread.sleep(500);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new NgaError(NgaError.Kind.NETWORK, stage, page, "采集已取消", error);
        }
    }
}
