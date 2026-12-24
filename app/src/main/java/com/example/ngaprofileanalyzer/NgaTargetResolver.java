package com.example.ngaprofileanalyzer;

final class NgaTargetResolver {
    interface Callback {
        void onSuccess(UserProfile profile);
        void onError(NgaError error);
    }

    static final class Target {
        final String input;
        final String uid;
        final String username;

        private Target(String input, String uid, String username) {
            this.input = input;
            this.uid = uid;
            this.username = username;
        }

        static Target parse(String value) throws NgaError {
            String input = value == null ? "" : value.trim();
            if (input.isEmpty()) {
                throw invalidInput("请输入 NGA UID 或用户名");
            }
            if (input.matches("[0-9]+")) {
                if (!input.matches("[1-9][0-9]{0,18}")) {
                    throw invalidInput("NGA UID 格式无效");
                }
                return new Target(input, input, null);
            }
            return new Target(input, null, NgaProfileParser.normalizeUsername(input));
        }
    }

    private final NgaPageTransport transport;

    NgaTargetResolver(NgaPageTransport transport) {
        this.transport = transport;
    }

    void resolve(String input, Callback callback) {
        final Target target;
        try {
            target = Target.parse(input);
        } catch (NgaError error) {
            callback.onError(error);
            return;
        }
        if (!transport.sessionReady()) {
            callback.onError(new NgaError(NgaError.Kind.SESSION_NOT_READY, NgaError.Stage.PROFILE, 0,
                    "NGA 会话尚未完成初始化，请稍后重试或重新登录"));
            return;
        }
        final String query;
        try {
            query = target.uid != null ? "uid=" + target.uid : "username=" + encode(target.username);
        } catch (NgaError error) {
            callback.onError(error);
            return;
        }
        String url = NgaPageTransport.BASE_URL
                + "nuke.php?__lib=ucp&__act=get&lite=js&noprefix&" + query;
        transport.load(url, NgaError.Stage.PROFILE, 0, new NgaPageTransport.Callback() {
            @Override
            public void onSuccess(String raw) {
                try {
                    callback.onSuccess(verify(NgaProfileParser.parse(raw), target));
                } catch (NgaError error) {
                    callback.onError(error);
                }
            }

            @Override
            public void onError(NgaError error) {
                callback.onError(error);
            }
        });
    }

    static UserProfile verify(UserProfile profile, Target target) throws NgaError {
        if (target.uid != null && !target.uid.equals(profile.uid)) {
            throw new NgaError(NgaError.Kind.UID_MISMATCH, NgaError.Stage.PROFILE, 0,
                    "NGA 返回的用户资料与目标 UID 不一致");
        }
        if (target.username != null && !target.username.equals(profile.username)) {
            throw new NgaError(NgaError.Kind.UID_MISMATCH, NgaError.Stage.PROFILE, 0,
                    "NGA 返回的用户资料与输入用户名不一致");
        }
        return profile;
    }

    private static String encode(String username) throws NgaError {
        return NgaProfileParser.encodeUsername(username);
    }

    private static NgaError invalidInput(String detail) {
        return new NgaError(NgaError.Kind.INVALID_INPUT, NgaError.Stage.PROFILE, 0, detail);
    }
}
