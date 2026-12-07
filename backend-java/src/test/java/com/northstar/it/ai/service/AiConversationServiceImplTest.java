package com.northstar.it.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.dto.ConversationCreateRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.mapper.AiConversationMapper;
import com.northstar.it.ai.mapper.AiMessageMapper;
import com.northstar.it.ai.vo.MessagePageVO;
import com.northstar.it.ai.vo.MessageVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class AiConversationServiceImplTest {

    private static final Long OWNER_ID = 10L;

    @Mock
    private AiConversationMapper conversationMapper;
    @Mock
    private AiMessageMapper messageMapper;

    private AiConversationServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AiConversation.class);
        TableInfoHelper.initTableInfo(assistant, AiMessage.class);
    }

    @BeforeEach
    void setUp() {
        service = new AiConversationServiceImpl(conversationMapper, messageMapper, new ObjectMapper());
        LoginUser user = new LoginUser();
        user.setUserId(OWNER_ID);
        user.setRealName("张三");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void foreignConversationIsRejected() {
        when(conversationMapper.selectById(5L)).thenReturn(conversation(5L, 99L));

        BizException ex = catchThrowableOfType(() -> service.detail(5L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DATA_SCOPE_DENIED);
    }

    @Test
    void missingConversationReturnsNotFound() {
        when(conversationMapper.selectById(5L)).thenReturn(null);

        BizException ex = catchThrowableOfType(() -> service.delete(5L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void messagesArePagedBackwardsAndReturnedInAscendingOrder() {
        when(conversationMapper.selectById(7L)).thenReturn(conversation(7L, OWNER_ID));
        when(messageMapper.selectList(any())).thenReturn(List.of(message(30L), message(29L), message(28L)));

        MessagePageVO page = service.messages(7L, 500L, 2);

        assertThat(page.hasMore()).isTrue();
        assertThat(page.list()).extracting(MessageVO::id).containsExactly(29L, 30L);
        assertThat(capturedMessageQuery().getParamNameValuePairs().values()).contains(7L, 500L);
    }

    @Test
    void noMoreWhenFetchedLessThanPageSizePlusOne() {
        when(conversationMapper.selectById(7L)).thenReturn(conversation(7L, OWNER_ID));
        when(messageMapper.selectList(any())).thenReturn(List.of(message(29L), message(28L)));

        MessagePageVO page = service.messages(7L, null, 20);

        assertThat(page.hasMore()).isFalse();
        assertThat(page.list()).extracting(MessageVO::id).containsExactly(28L, 29L);
        assertThat(capturedMessageQuery().getParamNameValuePairs().values()).contains(7L).doesNotContain(500L);
    }

    @Test
    void createBindsCurrentUserAndDefaultMode() {
        ConversationCreateRequest request = new ConversationCreateRequest();
        request.setTitle("VPN 排查");
        when(conversationMapper.insert(any(AiConversation.class))).thenReturn(1);

        service.create(request);

        ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
        verify(conversationMapper).insert(captor.capture());
        AiConversation saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(OWNER_ID);
        assertThat(saved.getMode()).isEqualTo("AUTO");
        assertThat(saved.getMessageCount()).isZero();
        assertThat(saved.getTitle()).isEqualTo("VPN 排查");
    }

    @Test
    void pageOnlyQueriesOwnConversations() {
        when(conversationMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<AiConversation> page = invocation.getArgument(0);
            page.setRecords(List.of(conversation(7L, OWNER_ID)));
            page.setTotal(1L);
            return page;
        });

        PageResult<?> result = service.page(1, 20);

        assertThat(result.getTotal()).isEqualTo(1L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<AiConversation>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(conversationMapper).selectPage(any(), captor.capture());
        LambdaQueryWrapper<AiConversation> wrapper = (LambdaQueryWrapper<AiConversation>) captor.getValue();
        wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(OWNER_ID);
    }

    @SuppressWarnings("unchecked")
    private LambdaQueryWrapper<AiMessage> capturedMessageQuery() {
        ArgumentCaptor<Wrapper<AiMessage>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(messageMapper).selectList(captor.capture());
        LambdaQueryWrapper<AiMessage> wrapper = (LambdaQueryWrapper<AiMessage>) captor.getValue();
        // MyBatis-Plus 的查询参数在生成 SQL 片段时才写入 paramNameValuePairs
        wrapper.getSqlSegment();
        return wrapper;
    }

    private AiConversation conversation(Long id, Long userId) {
        AiConversation conversation = new AiConversation();
        conversation.setId(id);
        conversation.setUserId(userId);
        conversation.setMode("AUTO");
        conversation.setMessageCount(0);
        conversation.setCreatedAt(LocalDateTime.now());
        return conversation;
    }

    private AiMessage message(Long id) {
        AiMessage message = new AiMessage();
        message.setId(id);
        message.setConversationId(7L);
        message.setRole("USER");
        message.setContent("hello-" + id);
        message.setCreatedAt(LocalDateTime.now());
        return message;
    }
}
