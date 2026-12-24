package com.example.ngaprofileanalyzer;

import org.json.JSONException;
import org.json.JSONObject;

final class NgaSession {
    final String uid;
    final String cid;
    final String userName;

    NgaSession(String uid, String cid, String userName) {
        if (uid == null || !uid.matches("[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("NGA UID 格式无效");
        }
        validateCredential(cid, "NGA CID 格式无效");
        this.uid = uid;
        this.cid = cid;
        this.userName = userName == null ? "" : userName;
        if (!this.userName.isEmpty()) {
            validateCredential(this.userName, "NGA 用户名格式无效");
        }
    }

    String toCookie() {
        return "ngaPassportUid=" + uid + "; ngaPassportCid=" + cid;
    }

    String toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("uid", uid);
        object.put("cid", cid);
        object.put("userName", userName);
        return object.toString();
    }

    static NgaSession fromJson(String json) throws JSONException {
        JSONObject object = new JSONObject(json);
        return new NgaSession(object.optString("uid"), object.optString("cid"),
                object.optString("userName"));
    }

    private static void validateCredential(String value, String message) {
        if (value == null || value.isEmpty() || value.length() > 4096
                || value.contains(";") || value.contains("\r") || value.contains("\n")) {
            throw new IllegalArgumentException(message);
        }
    }
}
