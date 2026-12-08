const api = require('../../utils/api.js');

const PAGE_SIZE = 20;

Page({
    data: {
        list: [],
        page: 1,
        hasMore: true,
        loading: false,
        viewState: 'loading',
        errorMessage: '',
    },

    onLoad() {
        if (!api.getToken()) {
            this.setData({ viewState: 'guest' });
            return;
        }
        this.load(true);
    },

    onShow() {
        if (this.data.viewState === 'ready') {
            this.load(true);
        }
    },

    onPullDownRefresh() {
        this.load(true).then(() => wx.stopPullDownRefresh());
    },

    onReachBottom() {
        if (this.data.hasMore && !this.data.loading) {
            this.load(false);
        }
    },

    load(reset) {
        if (!api.getToken()) {
            this.setData({ viewState: 'guest' });
            return Promise.resolve();
        }
        const page = reset ? 1 : this.data.page + 1;
        this.setData({ loading: true });
        return api.notices({ page, size: PAGE_SIZE })
            .then((result) => {
                const incoming = (result.list || []).map((n) => Object.assign({}, n, {
                    timeText: formatTime(n.createdAt),
                }));
                const list = reset ? incoming : this.data.list.concat(incoming);
                this.setData({
                    list,
                    page,
                    hasMore: !!result.hasMore,
                    loading: false,
                    viewState: 'ready',
                });
                // 进页面即视为已读，但保留本次渲染的未读小圆点，下次进来才消失
                this.markAllRead();
            })
            .catch((err) => {
                this.setData({
                    loading: false,
                    viewState: this.data.list.length ? 'ready' : 'error',
                    errorMessage: err.msg || '加载失败',
                });
            });
    },

    markAllRead() {
        const hasUnread = this.data.list.some((n) => !n.read);
        if (!hasUnread) {
            getApp().refreshNoticeBadge();
            return;
        }
        api.noticeRead([])
            .then(() => getApp().refreshNoticeBadge())
            .catch(() => {});
    },

    goTarget(e) {
        const postId = e.currentTarget.dataset.post;
        if (!postId) return;
        wx.navigateTo({ url: '/pages/detail/detail?id=' + postId });
    },

    goLogin() {
        api.goLogin();
    },

    handleRetry() {
        this.load(true);
    },
});

function formatTime(value) {
    if (!value) return '';
    const s = String(value).replace('T', ' ');
    if (s.length < 16) return s;
    const now = new Date();
    const date = new Date(s.replace(/-/g, '/'));
    const sameDay = date.toDateString() === now.toDateString();
    return sameDay ? s.slice(11, 16) : s.slice(0, 16);
}
