const api = require('./utils/api.js');

App({
    globalData: {
        appName: '路口',
        profile: null,
    },

    onLaunch() {
        // 有 token 才恢复登录态；游客不静默建号。
        // 账号在用户首次主动登录时创建，昵称由用户在登录页确认（微信合规）。
        if (api.getToken()) {
            api.profile()
                .then((profile) => {
                    this.globalData.profile = profile;
                })
                .catch(() => {
                    // token 过期等：保持游客态，不影响浏览
                });
        }
    },

    refreshProfile() {
        return api.profile().then((profile) => {
            this.globalData.profile = profile;
            return profile;
        });
    },

    /**
     * 「我的」tab 上的未读红点。没有 token 时直接清掉，避免游客看到红点。
     * 失败静默：红点不值得打扰用户。
     */
    refreshNoticeBadge() {
        if (!api.getToken()) {
            wx.removeTabBarBadge({ index: 2, fail() {} });
            return Promise.resolve(0);
        }
        return api.noticeUnreadCount()
            .then((res) => {
                const count = (res && res.count) || 0;
                if (count > 0) {
                    wx.setTabBarBadge({ index: 2, text: count > 99 ? '99+' : String(count), fail() {} });
                } else {
                    wx.removeTabBarBadge({ index: 2, fail() {} });
                }
                return count;
            })
            .catch(() => 0);
    },
});
