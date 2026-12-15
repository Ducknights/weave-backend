package com.weave.message.im.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.weave.message.common.feign.UserInfoFeign;
import com.weave.message.im.mapper.ConversationMapper;
import com.weave.message.im.mapper.ConversationMemberMapper;
import com.weave.message.im.model.constant.CacheTTL;
import com.weave.message.im.model.dto.ConversationMemberParam;
import com.weave.message.im.model.entity.Conversation;
import com.weave.message.im.model.entity.ConversationMember;
import com.weave.message.im.model.vo.ConversationVo;
import com.weave.message.im.service.ConversationService;
import com.weave.redis.annotation.RedisCacheEvict;
import com.weave.redis.annotation.RedisCacheable;
import lombok.RequiredArgsConstructor;
import com.weave.redis.constant.CacheKey;
import com.weave.model.util.CacheKeyUtil;
import com.weave.model.model.dto.UserBriefDto;
import com.weave.redis.util.RedisUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ConversationServiceImpl implements ConversationService {

    private final ConversationMapper conversationMapper;
    private final ConversationMemberMapper conversationMemberMapper;
    private final UserInfoFeign userInfoFeign;
    private final RedisUtil redisUtil;

    /**
     * 获取或创建私聊会话
     * @param userId1 用户1
     * @param userId2 用户2
     * @return 会话ID
     */
    @Override
    @Transactional
    public Long getOrCreatePrivateConversation(Long userId1, Long userId2) {
        // 排序
        Long smallId = Math.min(userId1, userId2);
        Long bigId = Math.max(userId1, userId2);

        // 尝试获取会话ID（查询条件在 Service 层构建）
        Conversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserSmallId, smallId)
                .eq(Conversation::getUserBigId, bigId));
        Long conversationId = conversation != null ? conversation.getId() : null;
        // 如果会话不存在则创建
        if (conversationId == null){
            conversationId = conversationMapper.createConversation(smallId, bigId);
            // 添加会话成员
            conversationMemberMapper.addConversationMember(
                    ConversationMemberParam.builder().conversationId(conversationId).userId(userId1).build());
            conversationMemberMapper.addConversationMember(
                    ConversationMemberParam.builder().conversationId(conversationId).userId(userId2).build());
        }
        return conversationId;
    }

    /**
     * 更新会话
     * @param conversationId 会话ID
     * @param content 内容
     */
    @Override
    @RedisCacheEvict(value = CacheKey.CONVERSATION, key = "#userId")
    public void updateConversation(Long userId, Long conversationId, String content) {
        conversationMapper.updateConversation(conversationId, content);
    }

    /**
     * 获取会话Vo列表
     */
    @Override
    public List<ConversationVo> getConversations(Long userId) {
        // 查找用户会话
        List<Conversation> conversations = findConversationsByUserId(userId);
        if (conversations == null || conversations.isEmpty()) {
            return Collections.emptyList();
        }
        return convertToConversationVo(userId, conversations);
    }

    /**
     * 查找用户会话
     */
    @RedisCacheable(value = CacheKey.CONVERSATION, key = "#userId", expire = CacheTTL.CONVERSATION_TTL)
    private List<Conversation> findConversationsByUserId(Long userId) {
        // 查找某个用户ID的全部会话（查询条件在 Service 层构建）
        // 按最后消息时间倒序：最近聊过的排最前面（MySQL 里 NULL 排最后，符合预期）
        return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserSmallId, userId)
                .or()
                .eq(Conversation::getUserBigId, userId)
                .orderByDesc(Conversation::getLastMessageTime)
                .orderByDesc(Conversation::getId));
    }

    /**
     * 将会话列表转换为会话VO列表
     */
    private List<ConversationVo> convertToConversationVo(Long userId, List<Conversation> conversations) {
        // 获取会话ID列表
        List<Long> conversationIds = conversations.stream().map(Conversation::getId).toList();

        // 查询会话用户信息（查询条件在 Service 层构建）
        Map<Long, ConversationMember> cuMap = conversationMemberMapper
                .selectList(new LambdaQueryWrapper<ConversationMember>()
                        .eq(ConversationMember::getUserId, userId)
                        .in(ConversationMember::getConversationId, conversationIds))
                .stream()
                .collect(Collectors.toMap(ConversationMember::getConversationId, cu -> cu));

        // 批量获取对方用户信息
        Set<Long> otherUserIds = conversations.stream()
                .map(c -> c.getUserSmallId().equals(userId) ? c.getUserBigId() : c.getUserSmallId())
                .collect(Collectors.toSet());
        Map<Long, UserBriefDto> userInfos = userInfoFeign.getUserInfosByIds(otherUserIds);

        // 组装VO
        return conversations.stream().map(c -> buildVo(userId, c, cuMap, userInfos)).toList();
    }

    /**
     * 构建会话VO对象
     */
    private ConversationVo buildVo(Long userId, Conversation conversation,
                                   Map<Long, ConversationMember> cuMap,
                                   Map<Long, UserBriefDto> userInfos) {
        // 获取对方用户ID
        Long otherUserId = conversation.getUserSmallId().equals(userId) ? conversation.getUserBigId() : conversation.getUserSmallId();
        UserBriefDto userDto = userInfos.get(otherUserId);
        // 获取会话用户信息
        ConversationMember cu = cuMap.get(conversation.getId());
        // 构建VO对象
        return ConversationVo.builder()
                .id(conversation.getId())
                .userId(userId)
                .otherUserId(otherUserId)
                .lastMessage(conversation.getLastMessage())
                .lastMessageTime(conversation.getLastMessageTime())
                .unreadMessageCount(cu.getUnreadCount())
                .otherUserNickname(userDto.getName())
                .otherUserAvatar(userDto.getAvatar())
                .online(redisUtil.hasKey(CacheKeyUtil.buildCacheKey(CacheKey.USER_ONLINE, otherUserId)))
                .build();
    }
}