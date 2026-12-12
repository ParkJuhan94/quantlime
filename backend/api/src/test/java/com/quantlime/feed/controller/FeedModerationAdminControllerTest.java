package com.quantlime.feed.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.quantlime.auth.jwt.JwtTokenProvider;
import com.quantlime.feed.domain.FeedCategory;
import com.quantlime.feed.domain.FeedComment;
import com.quantlime.feed.domain.FeedPost;
import com.quantlime.feed.domain.FeedReport;
import com.quantlime.feed.domain.FeedReportReason;
import com.quantlime.feed.domain.FeedReportTarget;
import com.quantlime.feed.repository.FeedCommentRepository;
import com.quantlime.feed.repository.FeedPostRepository;
import com.quantlime.feed.repository.FeedReportRepository;
import com.quantlime.support.MockedServicesApiTestSupport;
import com.quantlime.user.UserFixture;
import com.quantlime.user.domain.OAuthProvider;
import com.quantlime.user.domain.User;
import com.quantlime.user.domain.UserRole;
import com.quantlime.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@Tag("integration")
class FeedModerationAdminControllerTest extends MockedServicesApiTestSupport {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FeedPostRepository feedPostRepository;

    @Autowired
    private FeedCommentRepository feedCommentRepository;

    @Autowired
    private FeedReportRepository feedReportRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private String adminAuth;
    private String userAuth;
    private FeedPost hiddenPost;
    private FeedComment hiddenComment;

    @BeforeEach
    void setUp() {
        User admin = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "mod-admin"));
        User author = userRepository.save(UserFixture.createUser(OAuthProvider.GOOGLE, "mod-author"));
        adminAuth = "Bearer " + jwtTokenProvider.createAccessToken(admin.getId(), UserRole.ADMIN);
        userAuth = "Bearer " + jwtTokenProvider.createAccessToken(author.getId(), author.getRole());

        FeedPost post = FeedPost.of(author, FeedCategory.of("국내주식토론"), "숨김 글");
        post.hide();
        hiddenPost = feedPostRepository.save(post);
        FeedComment comment = FeedComment.of(author, hiddenPost, "숨김 댓글");
        comment.hide();
        hiddenComment = feedCommentRepository.save(comment);
        feedReportRepository.save(
            FeedReport.of(admin, FeedReportTarget.POST, hiddenPost.getId(), FeedReportReason.SPAM));
        feedReportRepository.save(
            FeedReport.of(admin, FeedReportTarget.COMMENT, hiddenComment.getId(), FeedReportReason.ABUSE));
    }

    @Test
    @DisplayName("[숨김 글·댓글 목록은 누적 신고 수와 사유별 건수를 함께 돌려준다]")
    void hiddenLists_includeReportCount() throws Exception {
        mockMvc.perform(get("/api/admin/feed-moderation/posts/hidden").header("Authorization", adminAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].reportCount").value(1))
            .andExpect(jsonPath("$.content[0].reasons[0].reason").value("SPAM"))
            .andExpect(jsonPath("$.content[0].reasons[0].label").value("도배/스팸"))
            .andExpect(jsonPath("$.content[0].reasons[0].count").value(1));
        mockMvc.perform(get("/api/admin/feed-moderation/comments/hidden").header("Authorization", adminAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].reportCount").value(1))
            .andExpect(jsonPath("$.content[0].reasons[0].reason").value("ABUSE"))
            .andExpect(jsonPath("$.content[0].reasons.length()").value(1));
    }

    @Test
    @DisplayName("[복구하면 다시 노출되고 누적 신고가 지워진다]")
    void restore_unhidesAndClearsReports() throws Exception {
        mockMvc.perform(post("/api/admin/feed-moderation/posts/" + hiddenPost.getId() + "/restore")
            .header("Authorization", adminAuth)).andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/feed-moderation/comments/" + hiddenComment.getId() + "/restore")
            .header("Authorization", adminAuth)).andExpect(status().isOk());

        assertThat(feedPostRepository.findById(hiddenPost.getId())).get().extracting(FeedPost::isHidden).isEqualTo(false);
        assertThat(feedCommentRepository.findById(hiddenComment.getId())).get().extracting(FeedComment::isHidden)
            .isEqualTo(false);
        assertThat(feedReportRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("[댓글 삭제는 댓글만, 글 삭제는 댓글과 신고 기록까지 지운다]")
    void delete_removesTargetsAndReports() throws Exception {
        mockMvc.perform(delete("/api/admin/feed-moderation/comments/" + hiddenComment.getId())
            .header("Authorization", adminAuth)).andExpect(status().isNoContent());
        assertThat(feedCommentRepository.findAll()).isEmpty();
        assertThat(feedPostRepository.findAll()).hasSize(1);
        assertThat(feedReportRepository.findAll()).hasSize(1);

        mockMvc.perform(delete("/api/admin/feed-moderation/posts/" + hiddenPost.getId())
            .header("Authorization", adminAuth)).andExpect(status().isNoContent());
        assertThat(feedPostRepository.findAll()).isEmpty();
        assertThat(feedReportRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("[없는 글·댓글의 복구와 삭제는 404다]")
    void missingTarget_returns404() throws Exception {
        mockMvc.perform(post("/api/admin/feed-moderation/posts/999999/restore").header("Authorization", adminAuth))
            .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/admin/feed-moderation/comments/999999").header("Authorization", adminAuth))
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("[일반 사용자는 403이고 아무것도 바뀌지 않는다]")
    void normalUser_isForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/feed-moderation/posts/hidden").header("Authorization", userAuth))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/feed-moderation/posts/" + hiddenPost.getId())
            .header("Authorization", userAuth)).andExpect(status().isForbidden());

        assertThat(feedPostRepository.findAll()).hasSize(1);
    }
}
