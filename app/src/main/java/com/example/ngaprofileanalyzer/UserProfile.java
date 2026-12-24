package com.example.ngaprofileanalyzer;

import org.json.JSONException;
import org.json.JSONObject;

final class UserProfile {
    final String uid;
    final String username;
    final Long postCount;
    final Long likeCount;
    final Long registerDate;
    final Long lastPost;
    final Long fame;
    final Long money;
    final String ipLoc;

    UserProfile(String uid, String username, Long postCount, Long likeCount, Long registerDate,
                Long lastPost, Long fame, Long money, String ipLoc) {
        this.uid = uid;
        this.username = username;
        this.postCount = postCount;
        this.likeCount = likeCount;
        this.registerDate = registerDate;
        this.lastPost = lastPost;
        this.fame = fame;
        this.money = money;
        this.ipLoc = ipLoc;
    }

    JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("uid", uid);
        object.put("username", username);
        object.put("posts", optional(postCount));
        object.put("total_likes", optional(likeCount));
        object.put("registration_timestamp", optional(registerDate));
        object.put("last_post_timestamp", optional(lastPost));
        object.put("background", background());
        return object;
    }

    static JSONObject optional(Object value) throws JSONException {
        JSONObject object = new JSONObject();
        if (value == null) {
            object.put("status", "missing");
        } else {
            object.put("status", "available");
            object.put("value", value);
        }
        return object;
    }

    private JSONObject background() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("fame", optional(fame));
        object.put("money", optional(money));
        object.put("ip_location", optional(ipLoc));
        object.put("usage", "背景资料，不作为单独的分类证据");
        return object;
    }
}
