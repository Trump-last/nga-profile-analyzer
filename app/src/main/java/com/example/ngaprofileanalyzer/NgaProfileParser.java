package com.example.ngaprofileanalyzer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.Charset;
import java.util.Iterator;
import java.util.Locale;

final class NgaProfileParser {
    private static final Charset GBK = Charset.forName("GBK");
    private static final String PREFIX = "window.script_muti_get_var_store=";

    private NgaProfileParser() {
    }

    static String normalizeUsername(String value) throws NgaError {
        String username = value == null ? "" : value.trim();
        if (username.isEmpty() || username.length() > 100) {
            throw invalid("NGA 用户名格式无效");
        }
        for (int index = 0; index < username.length(); index++) {
            if (Character.isISOControl(username.charAt(index))) {
                throw invalid("NGA 用户名不能包含控制字符");
            }
        }
        return username;
    }

    static String encodeUsername(String value) throws NgaError {
        String username = normalizeUsername(value);
        StringBuilder encoded = new StringBuilder();
        for (byte item : username.getBytes(GBK)) {
            int byteValue = item & 0xff;
            if ((byteValue >= 'a' && byteValue <= 'z') || (byteValue >= 'A' && byteValue <= 'Z')
                    || (byteValue >= '0' && byteValue <= '9') || byteValue == '-' || byteValue == '.'
                    || byteValue == '_' || byteValue == '~') {
                encoded.append((char) byteValue);
            } else {
                encoded.append('%');
                String hex = Integer.toHexString(byteValue).toUpperCase(Locale.ROOT);
                encoded.append(hex.length() == 1 ? "0" : "").append(hex);
            }
        }
        return encoded.toString();
    }

    static UserProfile parse(String raw) throws NgaError {
        if (raw == null) {
            throw invalid("NGA 用户资料格式异常");
        }
        String text = raw.trim();
        if (text.startsWith("<")) {
            if (text.contains("你必须登录")) {
                throw new NgaError(NgaError.Kind.AUTHENTICATION, NgaError.Stage.PROFILE, 0,
                        "NGA 登录已失效，请重新登录");
            }
            throw new NgaError(NgaError.Kind.ACCESS_DENIED, NgaError.Stage.PROFILE, 0,
                    "NGA 暂时无法提供用户资料");
        }
        if (text.startsWith(PREFIX)) {
            text = text.substring(PREFIX.length()).trim();
        }
        if (text.endsWith(";")) {
            text = text.substring(0, text.length() - 1);
        }
        try {
            JSONObject root = new JSONObject(text);
            String error = errors(root);
            if (!error.isEmpty()) {
                if (error.contains("你必须登录") || error.contains("需要登录") || error.contains("登录后才能")) {
                    throw new NgaError(NgaError.Kind.AUTHENTICATION, NgaError.Stage.PROFILE, 0,
                            "NGA 登录已失效，请重新登录");
                }
                if (error.contains("找不到用户")) {
                    throw new NgaError(NgaError.Kind.NO_CONTENT, NgaError.Stage.PROFILE, 0,
                            "NGA 找不到该用户，请检查输入");
                }
                throw new NgaError(NgaError.Kind.ACCESS_DENIED, NgaError.Stage.PROFILE, 0,
                        "NGA 暂时无法提供用户资料");
            }
            JSONObject data = root.optJSONObject("data");
            JSONObject profile = data == null ? null : data.optJSONObject("0");
            if (profile == null) {
                throw invalid("NGA 用户资料格式异常");
            }
            String uid = scalar(profile.opt("uid"));
            String username = profile.optString("username", "");
            if (!uid.matches("[1-9][0-9]{0,18}") || username.trim().isEmpty()) {
                throw invalid("NGA 用户资料缺少有效 UID 或用户名");
            }
            return new UserProfile(uid, username,
                    nonnegative(profile.opt("posts")), likes(profile.opt("more_info")),
                    nonnegative(profile.opt("regdate")), nonnegative(profile.opt("lastpost")),
                    integer(profile.opt("fame")), integer(profile.opt("money")),
                    cleanLocation(profile.opt("ipLoc")));
        } catch (JSONException error) {
            throw new NgaError(NgaError.Kind.INVALID_RESPONSE, NgaError.Stage.PROFILE, 0,
                    "NGA 用户资料格式异常", error);
        }
    }

    private static Long likes(Object value) {
        Long result = null;
        boolean invalid = false;
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            for (Iterator<String> iterator = object.keys(); iterator.hasNext(); ) {
                JSONObject entry = object.optJSONObject(iterator.next());
                if (entry != null && scalar(entry.opt("type")).equals("8")) {
                    Long likes = nonnegative(entry.opt("data"));
                    if (likes == null || (result != null && !result.equals(likes))) {
                        invalid = true;
                    } else {
                        result = likes;
                    }
                }
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int index = 0; index < array.length(); index++) {
                JSONObject entry = array.optJSONObject(index);
                if (entry != null && scalar(entry.opt("type")).equals("8")) {
                    Long likes = nonnegative(entry.opt("data"));
                    if (likes == null || (result != null && !result.equals(likes))) {
                        invalid = true;
                    } else {
                        result = likes;
                    }
                }
            }
        }
        return invalid ? null : result;
    }

    private static String errors(JSONObject root) {
        StringBuilder value = new StringBuilder();
        Object error = root.opt("error");
        if (error instanceof JSONObject) {
            JSONObject object = (JSONObject) error;
            for (Iterator<String> iterator = object.keys(); iterator.hasNext(); ) {
                value.append(scalar(object.opt(iterator.next())));
            }
        } else if (error != null) {
            value.append(scalar(error));
        }
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            value.append(scalar(data.opt("__MESSAGE")));
        }
        return value.toString();
    }

    private static Long nonnegative(Object value) {
        Long result = integer(value);
        return result == null || result < 0 ? null : result;
    }

    private static Long integer(Object value) {
        String raw = scalar(value);
        if (!raw.matches("-?(0|[1-9][0-9]*)")) {
            return null;
        }
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String cleanLocation(Object value) {
        String location = scalar(value).trim();
        return location.isEmpty() || location.length() > 80 ? null : location;
    }

    private static String scalar(Object value) {
        return value == null || value == JSONObject.NULL ? "" : String.valueOf(value).trim();
    }

    private static NgaError invalid(String detail) {
        return new NgaError(NgaError.Kind.INVALID_RESPONSE, NgaError.Stage.PROFILE, 0, detail);
    }
}
