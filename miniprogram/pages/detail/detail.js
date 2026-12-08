const api = require('../../utils/api.js');

const OUTCOME_LABELS = { worth: '值得', regret: '后悔', watching: '观察中' };

/** 后端时间格式为 yyyy-MM-dd HH:mm:ss，截到分钟展示 */
function formatTime(value) {
    if (!value) return '';
    const s = String(value).replace('T', ' ');
    return s.length >= 16 ? s.slice(0, 16) : s;
}

/** 把后端原始字段加工成视图需要的展示字段 */
function decorate(post) {
    if (!post) return post;
    const options = (post.options || []).map((opt) => Object.assign({}, opt, {
        chosen: post.chosenOptionId != null && post.chosenOptionId === opt.id,
    }));
    const comments = (post.comments || []).map((c) => Object.assign({}, c, {
        outcomeLabel: OUTCOME_LABELS[c.outcomeTag] || '',
        timeText: formatTime(c.createdAt),
    }));
    return Object.assign({}, post, {
        options,
        comments,
        sceneTags: (post.scene || '').split(',').filter(Boolean),
        outcomeLabel: OUTCOME_LABELS[post.outcome] || '',
        timeText: formatTime(post.createdAt),
        deadlineText: formatTime(post.deadline),
    });
}

Page({
    data: {
        postId: null,
        post: null,
        solutions: [],
        viewState: 'loading',
        errorMessage: '',

        // 投票
        selectedOptionId: null,
        voting: false,
        voted: false,
        revealAnim: false,

        // 方案输入
        solutionInput: '',
        addingSolution: false,

        // 评论输入
        commentInput: '',
        addingComment: false,
        outcomeTag: '',
        commentAuthorType: '',

        // 建议分页（首屏 20 条，其余按需加载）
        commentsPage: 1,
        commentsHasMore: false,
        loadingMoreComments: false,

        // 回访输入（仅发起者可见）
        showFollowUp: false,
        followOutcome: 'worth',
        followNote: '',
        followChosenId: null,
        submittingFollowUp: false,

        // 举报
        reporting: false,

        // 收藏
        favoriting: false,
    },

    onLoad(options) {
        const id = options.id;
        if (!id) {
            this.setData({ viewState: 'error', errorMessage: '缺少话题编号' });
            return;
        }
        this.setData({ postId: id });
        this.loadAll();
    },

    loadAll() {
        this.setData({ viewState: 'loading' });
        Promise.all([
            api.detail(this.data.postId),
            api.solutions(this.data.postId),
        ])
            .then((result) => {
                const post = decorate(result[0]);
                this.setData({
                    post,
                    solutions: result[1] || [],
                    voted: post.myOptionId != null,
                    selectedOptionId: post.myOptionId || null,
                    followChosenId: post.chosenOptionId || null,
                    followOutcome: post.outcome || 'worth',
                    followNote: post.outcomeNote || '',
                    commentsPage: 1,
                    commentsHasMore: !!post.commentsHasMore,
                    viewState: 'ready',
                });
            })
            .catch((err) => {
                this.setData({ viewState: 'error', errorMessage: err.msg || '加载失败' });
            });
    },

    // ---------- 投票 ----------
    onSelectOption(e) {
        if (this.data.voted || this.data.post.status === 'closed') {
            return;
        }
        this.setData({ selectedOptionId: e.currentTarget.dataset.id });
    },

    submitVote() {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        if (!this.data.selectedOptionId) {
            wx.showToast({ title: '请先选择一个选项', icon: 'none' });
            return;
        }
        if (this.data.voted) {
            return;
        }
        this.setData({ voting: true });
        api.vote(this.data.postId, this.data.selectedOptionId)
            .then((post) => {
                this.setData({
                    post: decorate(post),
                    voted: true,
                    voting: false,
                    revealAnim: true,
                });
                wx.vibrateShort({ type: 'light' });
                wx.showToast({ title: '已投票，结果揭晓', icon: 'none' });
                return api.solutions(this.data.postId);
            })
            .then((solutions) => {
                this.setData({ solutions: solutions || [] });
            })
            .catch((err) => {
                this.setData({ voting: false });
                wx.showToast({ title: err.msg || '投票失败', icon: 'none' });
            });
    },

    // ---------- 方案 ----------
    onSolutionInput(e) {
        this.setData({ solutionInput: e.detail.value });
    },

    addSolution() {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        const content = (this.data.solutionInput || '').trim();
        if (!content) {
            wx.showToast({ title: '请写下你的方案', icon: 'none' });
            return;
        }
        this.setData({ addingSolution: true });
        api.addSolution(this.data.postId, content)
            .then(() => {
                this.setData({ solutionInput: '' });
                wx.showToast({ title: '方案已提交', icon: 'success' });
                return api.solutions(this.data.postId);
            })
            .then((solutions) => {
                this.setData({ solutions: solutions || [], addingSolution: false });
            })
            .catch((err) => {
                this.setData({ addingSolution: false });
                wx.showToast({ title: err.msg || '提交失败', icon: 'none' });
            });
    },

    likeSolution(e) {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        const id = e.currentTarget.dataset.id;
        api.likeSolution(id)
            .then(() => api.solutions(this.data.postId))
            .then((solutions) => this.setData({ solutions: solutions || [] }))
            .catch((err) => wx.showToast({ title: err.msg || '操作失败', icon: 'none' }));
    },

    adoptSolution(e) {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        const id = e.currentTarget.dataset.id;
        wx.showModal({
            title: '采纳方案',
            content: '采纳后方案作者将获得一颗星星及对应领域标签，确认吗？',
            success: (res) => {
                if (!res.confirm) return;
                api.adoptSolution(this.data.postId, id)
                    .then(() => api.solutions(this.data.postId))
                    .then((solutions) => {
                        this.setData({ solutions: solutions || [] });
                        wx.showToast({ title: '已采纳', icon: 'success' });
                    })
                    .catch((err) => wx.showToast({ title: err.msg || '操作失败', icon: 'none' }));
            },
        });
    },

    // ---------- 评论 ----------
    onCommentInput(e) {
        this.setData({ commentInput: e.detail.value });
    },

    onOutcomeTag(e) {
        const tag = e.currentTarget.dataset.tag;
        this.setData({ outcomeTag: this.data.outcomeTag === tag ? '' : tag });
    },

    onCommentAuthorType(e) {
        const type = e.currentTarget.dataset.type;
        this.setData({ commentAuthorType: this.data.commentAuthorType === type ? '' : type });
    },

    addComment() {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        const content = (this.data.commentInput || '').trim();
        if (!content) {
            wx.showToast({ title: '请写下你的建议', icon: 'none' });
            return;
        }
        if (!this.data.commentAuthorType) {
            wx.showToast({ title: '请先选择你的身份', icon: 'none' });
            return;
        }
        this.setData({ addingComment: true });
        const payload = {
            content,
            authorType: this.data.commentAuthorType,
        };
        if (this.data.outcomeTag) {
            payload.outcomeTag = this.data.outcomeTag;
        }
        api.comments(this.data.postId, payload)
            .then(() => {
                this.setData({
                    commentInput: '',
                    outcomeTag: '',
                    commentAuthorType: '',
                    addingComment: false,
                });
                wx.showToast({ title: '建议已发布', icon: 'success' });
                return api.detail(this.data.postId);
            })
            .then((post) => this.setData({
                post: decorate(post),
                commentsPage: 1,
                commentsHasMore: !!post.commentsHasMore,
            }))
            .catch((err) => {
                this.setData({ addingComment: false });
                wx.showToast({ title: err.msg || '发布失败', icon: 'none' });
            });
    },

    /** 追加下一页建议 */
    loadMoreComments() {
        if (this.data.loadingMoreComments || !this.data.commentsHasMore) return;
        const page = this.data.commentsPage + 1;
        this.setData({ loadingMoreComments: true });
        api.commentPage(this.data.postId, { page, size: 20 })
            .then((result) => {
                const incoming = (result.list || []).map((c) => Object.assign({}, c, {
                    outcomeLabel: OUTCOME_LABELS[c.outcomeTag] || '',
                    timeText: formatTime(c.createdAt),
                }));
                const post = this.data.post || {};
                this.setData({
                    post: Object.assign({}, post, {
                        comments: (post.comments || []).concat(incoming),
                    }),
                    commentsPage: page,
                    commentsHasMore: !!result.hasMore,
                    loadingMoreComments: false,
                });
            })
            .catch((err) => {
                this.setData({ loadingMoreComments: false });
                wx.showToast({ title: err.msg || '加载失败', icon: 'none' });
            });
    },

    /** 建议点赞，就地更新那一条，避免整页重载 */
    likeComment(e) {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        const id = Number(e.currentTarget.dataset.id);
        api.likeComment(id)
            .then((res) => {
                const post = this.data.post || {};
                const comments = (post.comments || []).map((c) => {
                    if (c.id !== id) return c;
                    const liked = !!(res && res.liked);
                    const base = c.likeCount || 0;
                    return Object.assign({}, c, {
                        liked,
                        likeCount: Math.max(0, base + (liked ? 1 : -1)),
                    });
                });
                this.setData({ post: Object.assign({}, post, { comments }) });
            })
            .catch((err) => wx.showToast({ title: err.msg || '操作失败', icon: 'none' }));
    },

    // ---------- 回访 ----------
    toggleFollowUp() {
        this.setData({ showFollowUp: !this.data.showFollowUp });
    },

    onOutcomeChange(e) {
        this.setData({ followOutcome: e.currentTarget.dataset.value });
    },

    onFollowChosen(e) {
        const id = e.currentTarget.dataset.id;
        this.setData({ followChosenId: this.data.followChosenId === id ? null : id });
    },

    onFollowNote(e) {
        this.setData({ followNote: e.detail.value });
    },

    submitFollowUp() {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        if (!this.data.followChosenId) {
            wx.showToast({ title: '请选择最终结果', icon: 'none' });
            return;
        }
        this.setData({ submittingFollowUp: true });
        const payload = {
            choseOptionId: this.data.followChosenId,
            outcome: this.data.followOutcome,
            note: this.data.followNote,
        };
        api.submitFollowUp(this.data.postId, payload)
            .then(() => {
                this.setData({ submittingFollowUp: false, showFollowUp: false });
                wx.showToast({ title: '已记录，进入案例库', icon: 'none' });
                return api.detail(this.data.postId);
            })
            .then((post) => this.setData({ post: decorate(post) }))
            .catch((err) => {
                this.setData({ submittingFollowUp: false });
                wx.showToast({ title: err.msg || '提交失败', icon: 'none' });
            });
    },

    handleRetry() {
        this.loadAll();
    },

    /** 举报帖子 */
    // ---------- 收藏 ----------
    toggleFavorite() {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        if (this.data.favoriting) return;
        this.setData({ favoriting: true });
        api.toggleFavorite(this.data.postId)
            .then((res) => {
                const post = this.data.post || {};
                const favorited = !!(res && res.favorited);
                this.setData({
                    post: Object.assign({}, post, { favorited }),
                    favoriting: false,
                });
                wx.showToast({ title: favorited ? '已收藏' : '已取消收藏', icon: 'none' });
            })
            .catch((err) => {
                this.setData({ favoriting: false });
                wx.showToast({ title: err.msg || '操作失败', icon: 'none' });
            });
    },

    // ---------- 分享 ----------
    /** 转发给好友：标题用决策本身，比「路口」有信息量得多 */
    onShareAppMessage() {
        const post = this.data.post || {};
        return {
            title: post.title || '路口 · 人生决策',
            path: '/pages/detail/detail?id=' + this.data.postId,
        };
    },

    /** 分享到朋友圈 */
    onShareTimeline() {
        const post = this.data.post || {};
        return {
            title: post.title || '路口 · 人生决策',
            query: 'id=' + this.data.postId,
        };
    },

    // ---------- 删除自己的内容 ----------
    /** 删除自己发起的决策：软删，返回上一页 */
    onDeletePost() {
        wx.showModal({
            title: '删除决策',
            content: '删除后这条决策将从信息流和案例库中消失，已有的投票与方案记录会保留但不再展示。确定删除吗？',
            confirmText: '删除',
            confirmColor: '#B9562C',
            success: (res) => {
                if (!res.confirm) return;
                api.deletePost(this.data.postId)
                    .then(() => {
                        wx.showToast({ title: '已删除', icon: 'success' });
                        setTimeout(() => wx.navigateBack(), 600);
                    })
                    .catch((err) => wx.showToast({ title: err.msg || '删除失败', icon: 'none' }));
            },
        });
    },

    /** 删除自己提交的方案；已采纳的方案后端会拒绝 */
    onDeleteSolution(e) {
        const id = e.currentTarget.dataset.id;
        wx.showModal({
            title: '删除方案',
            content: '确定删除这条方案吗？',
            confirmText: '删除',
            confirmColor: '#B9562C',
            success: (res) => {
                if (!res.confirm) return;
                api.deleteSolution(id)
                    .then(() => api.solutions(this.data.postId))
                    .then((solutions) => {
                        this.setData({ solutions: solutions || [] });
                        wx.showToast({ title: '已删除', icon: 'success' });
                    })
                    .catch((err) => wx.showToast({ title: err.msg || '删除失败', icon: 'none' }));
            },
        });
    },

    /** 删除自己发的建议，就地刷新详情 */
    onDeleteComment(e) {
        const id = e.currentTarget.dataset.id;
        wx.showModal({
            title: '删除建议',
            content: '确定删除这条建议吗？',
            confirmText: '删除',
            confirmColor: '#B9562C',
            success: (res) => {
                if (!res.confirm) return;
                api.deleteComment(id)
                    .then(() => this.loadAll())
                    .then(() => wx.showToast({ title: '已删除', icon: 'success' }))
                    .catch((err) => wx.showToast({ title: err.msg || '删除失败', icon: 'none' }));
            },
        });
    },

    onReport() {
        this.reportTarget('post', Number(this.data.postId));
    },

    /** 举报单条建议 */
    onReportComment(e) {
        this.reportTarget('comment', Number(e.currentTarget.dataset.id));
    },

    /** 举报：先选原因，再提交；同一内容只能举报一次 */
    reportTarget(targetType, targetId) {
        if (!api.getToken()) {
            api.goLogin();
            return;
        }
        if (this.data.reporting || !targetId) return;
        const reasons = ['违法违规内容', '色情低俗', '广告营销', '人身攻击', '虚假信息'];
        wx.showActionSheet({
            itemList: reasons,
            success: (res) => {
                const reason = reasons[res.tapIndex];
                if (!reason) return;
                this.setData({ reporting: true });
                api.report({ targetType, targetId, reason })
                    .then(() => {
                        this.setData({ reporting: false });
                        wx.showToast({ title: '已收到举报，我们会尽快处理', icon: 'none' });
                    })
                    .catch((err) => {
                        this.setData({ reporting: false });
                        wx.showToast({ title: err.msg || '举报失败', icon: 'none' });
                    });
            },
        });
    },
});
