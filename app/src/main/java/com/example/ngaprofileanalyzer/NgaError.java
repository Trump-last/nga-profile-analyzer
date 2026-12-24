package com.example.ngaprofileanalyzer;

import java.io.IOException;

final class NgaError extends IOException {
    enum Stage {
        NONE("内容检查"), PROFILE("用户资料"), TOPICS("主题"), REPLIES("回复"), PARTICIPATION("参与详情");

        final String label;

        Stage(String label) {
            this.label = label;
        }
    }

    enum Kind {
        AUTHENTICATION, SESSION_NOT_READY, ACCESS_DENIED, RATE_LIMITED, SERVER, NETWORK, INVALID_RESPONSE,
        UID_MISMATCH, NO_CONTENT, INVALID_INPUT, SERVER_BUSY
    }

    final Stage stage;
    final int page;
    final Kind kind;
    final Integer retryAfterSeconds;
    private final String detail;

    NgaError(Kind kind, Stage stage, int page, String detail) {
        this(kind, stage, page, detail, null, null);
    }

    NgaError(Kind kind, Stage stage, int page, String detail, Integer retryAfterSeconds) {
        this(kind, stage, page, detail, retryAfterSeconds, null);
    }

    NgaError(Kind kind, Stage stage, int page, String detail, Throwable cause) {
        this(kind, stage, page, detail, null, cause);
    }

    private NgaError(Kind kind, Stage stage, int page, String detail,
                     Integer retryAfterSeconds, Throwable cause) {
        super(detail, cause);
        this.kind = kind;
        this.stage = stage;
        this.page = page;
        this.detail = detail;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    static NgaError fromHttp(Stage stage, int page, int status, Integer retryAfterSeconds) {
        if (status == 401) {
            return new NgaError(Kind.AUTHENTICATION, stage, page, "NGA 登录已失效，请重新登录");
        }
        if (status == 403) {
            return new NgaError(Kind.ACCESS_DENIED, stage, page, "NGA 拒绝访问，请检查访问权限");
        }
        if (status == 429) {
            return new NgaError(Kind.RATE_LIMITED, stage, page, "NGA 请求过于频繁，请稍后手动重试", retryAfterSeconds);
        }
        if (status >= 500) {
            return new NgaError(Kind.SERVER, stage, page, "NGA 服务暂时不可用（HTTP " + status + "）", retryAfterSeconds);
        }
        return new NgaError(Kind.ACCESS_DENIED, stage, page, "NGA 请求失败（HTTP " + status + "）", retryAfterSeconds);
    }

    boolean isGlobal() {
        return !isLocalParticipationFailure();
    }

    boolean isLocalParticipationFailure() {
        return stage == Stage.PARTICIPATION && (kind == Kind.NETWORK
                || kind == Kind.INVALID_RESPONSE || kind == Kind.NO_CONTENT);
    }

    String displayMessage() {
        String context = stage == Stage.NONE || page <= 0
                ? stage.label : stage.label + "采集 · 第 " + page + " 页";
        StringBuilder message = new StringBuilder(context).append('\n').append(detail);
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            message.append("\n建议等待 ").append(retryAfterSeconds).append(" 秒后重试");
        }
        return message.toString();
    }
}
