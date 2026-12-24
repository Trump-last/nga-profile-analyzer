package com.example.ngaprofileanalyzer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

final class NgaThreadParser {
    private static final String PREFIX = "window.script_muti_get_var_store=";

    static final int MAX_TOPIC_BODY_CHARS = 200;

    static final class Floor {
        final String uid;
        final String pid;
        final int lou;
        final long postDate;
        final String content;
        final boolean contentTruncated;

        Floor(String uid, String pid, int lou, long postDate, String content, boolean contentTruncated) {
            this.uid = uid;
            this.pid = pid;
            this.lou = lou;
            this.postDate = postDate;
            this.content = content;
            this.contentTruncated = contentTruncated;
        }
    }

    static final class Page {
        final List<Floor> floors;
        final int page;
        final int totalRows;
        final int pageSize;
        final boolean mainSeen;

        Page(List<Floor> floors, int page, int totalRows, int pageSize, boolean mainSeen) {
            this.floors = Collections.unmodifiableList(new ArrayList<>(floors));
            this.page = page;
            this.totalRows = totalRows;
            this.pageSize = pageSize;
            this.mainSeen = mainSeen;
        }

        boolean paginationKnown() {
            return page > 0 && totalRows >= 0 && pageSize > 0;
        }

        boolean complete() {
            return paginationKnown() && (long) page * pageSize >= totalRows;
        }

        boolean hasNext() {
            return paginationKnown() && (long) page * pageSize < totalRows;
        }
    }

    private NgaThreadParser() {
    }

    static Page parse(String raw, String uid, String tid, int requestedPage) throws NgaError {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("<")) {
            if (text.contains("你必须登录")) {
                throw new NgaError(NgaError.Kind.AUTHENTICATION, NgaError.Stage.PARTICIPATION,
                        requestedPage, "NGA 登录已失效，请重新登录");
            }
            throw new NgaError(NgaError.Kind.ACCESS_DENIED, NgaError.Stage.PARTICIPATION,
                    requestedPage, "NGA 暂时无法提供主题详情");
        }
        if (text.startsWith(PREFIX)) {
            text = text.substring(PREFIX.length()).trim();
        }
        if (text.endsWith(";")) {
            text = text.substring(0, text.length() - 1);
        }
        try {
            JSONObject root = new JSONObject(text);
            String business = businessMessage(root);
            if (business.contains("你必须登录") || business.contains("需要登录")
                    || business.contains("登录后才能")) {
                throw new NgaError(NgaError.Kind.AUTHENTICATION, NgaError.Stage.PARTICIPATION,
                        requestedPage, "NGA 登录已失效，请重新登录");
            }
            if (business.contains("没有符合条件的结果")) {
                throw new NgaError(NgaError.Kind.NO_CONTENT, NgaError.Stage.PARTICIPATION,
                        requestedPage, "作者详情结果无法确认");
            }
            if (business.contains("服务器忙") || business.contains("服务繁忙")
                    || business.contains("服务器繁忙")) {
                throw new NgaError(NgaError.Kind.SERVER_BUSY, NgaError.Stage.PARTICIPATION,
                        requestedPage, "NGA 服务繁忙，请稍后重试");
            }
            if (!business.isEmpty()) {
                throw new NgaError(NgaError.Kind.ACCESS_DENIED, NgaError.Stage.PARTICIPATION,
                        requestedPage, "NGA 暂时无法提供主题详情");
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                throw invalid(requestedPage);
            }
            JSONObject topic = data.optJSONObject("__T");
            if (topic != null && !tid.equals(scalar(topic.opt("tid")))) {
                throw mismatch(requestedPage);
            }
            int totalRows = integer(data.opt("__R__ROWS"), -1);
            int pageSize = integer(data.opt("__R__ROWS_PAGE"), -1);
            int actualPage = integer(data.opt("__PAGE"), -1);
            if (actualPage != requestedPage || totalRows < 0 || pageSize <= 0) {
                throw invalid(requestedPage);
            }
            List<JSONObject> rows = rows(data.opt("__R"));
            List<Floor> floors = new ArrayList<>();
            boolean mainSeen = false;
            for (JSONObject row : rows) {
                if (row == null || unavailable(row)) {
                    continue;
                }
                if (!uid.equals(scalar(row.opt("authorid")))) {
                    throw mismatch(requestedPage);
                }
                String rowTid = scalar(row.opt("tid"));
                if (!rowTid.isEmpty() && !tid.equals(rowTid)) {
                    throw mismatch(requestedPage);
                }
                String pid = scalar(row.opt("pid"));
                int lou = integer(row.opt("lou"), -1);
                if (!pid.matches("[0-9]{1,19}") || lou < 0) {
                    throw invalid(requestedPage);
                }
                long postDate = timestamp(row.opt("postdate"));
                String fullContent = lou == 0 ? NgaClient.clean(row.optString("content")) : "";
                boolean contentTruncated = fullContent.length() > MAX_TOPIC_BODY_CHARS;
                String content = NgaClient.truncate(fullContent, MAX_TOPIC_BODY_CHARS);
                floors.add(new Floor(uid, pid, lou, postDate, content, contentTruncated));
                mainSeen |= lou == 0;
            }
            return new Page(floors, actualPage, totalRows, pageSize, mainSeen);
        } catch (JSONException error) {
            throw new NgaError(NgaError.Kind.INVALID_RESPONSE, NgaError.Stage.PARTICIPATION,
                    requestedPage, "NGA 主题详情格式异常", error);
        }
    }

    private static List<JSONObject> rows(Object value) throws NgaError {
        List<JSONObject> result = new ArrayList<>();
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int index = 0; index < array.length(); index++) {
                result.add(array.optJSONObject(index));
            }
            return result;
        }
        if (!(value instanceof JSONObject)) {
            return result;
        }
        JSONObject object = (JSONObject) value;
        List<String> keys = new ArrayList<>();
        for (Iterator<String> iterator = object.keys(); iterator.hasNext(); ) {
            String key = iterator.next();
            if (key.matches("[0-9]{1,6}")) {
                keys.add(key);
            }
        }
        Collections.sort(keys, (left, right) -> Integer.compare(Integer.parseInt(left), Integer.parseInt(right)));
        for (String key : keys) {
            result.add(object.optJSONObject(key));
        }
        return result;
    }

    private static String businessMessage(JSONObject root) {
        StringBuilder value = new StringBuilder();
        value.append(scalar(root.opt("error")));
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            value.append(scalar(data.opt("__MESSAGE")));
        }
        return value.toString();
    }

    private static boolean unavailable(JSONObject object) {
        for (String key : new String[]{"denied", "error"}) {
            Object value = object.opt(key);
            if (value instanceof String && !((String) value).trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static long timestamp(Object value) {
        String raw = scalar(value);
        if (!raw.matches("[0-9]{1,11}")) {
            return -1;
        }
        try {
            long timestamp = Long.parseLong(raw);
            return timestamp > Long.MAX_VALUE / 1000 ? -1 : timestamp;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int integer(Object value, int fallback) {
        String raw = scalar(value);
        if (!raw.matches("-?[0-9]{1,9}")) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static String scalar(Object value) {
        return value == null || value == JSONObject.NULL ? "" : String.valueOf(value).trim();
    }

    private static NgaError invalid(int page) {
        return new NgaError(NgaError.Kind.INVALID_RESPONSE, NgaError.Stage.PARTICIPATION,
                page, "NGA 主题详情格式或分页信息异常");
    }

    private static NgaError mismatch(int page) {
        return new NgaError(NgaError.Kind.UID_MISMATCH, NgaError.Stage.PARTICIPATION,
                page, "NGA 返回的主题详情与目标用户或主题不一致");
    }
}
