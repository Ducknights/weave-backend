package com.weave.draft.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.weave.draft.exception.BusinessException;
import com.weave.draft.mapper.DraftMapper;
import com.weave.draft.mapper.DraftResourceMapper;
import com.weave.draft.model.dto.DraftDto;
import com.weave.draft.model.entity.Draft;
import com.weave.draft.model.entity.DraftResource;
import com.weave.draft.model.enums.DraftApiStatus;
import com.weave.draft.model.enums.DraftStateEvent;
import com.weave.draft.model.enums.DraftStatus;
import com.weave.draft.model.vo.DraftVo;
import com.weave.draft.model.vo.FileObjectInfo;
import com.weave.draft.service.DraftService;
import com.weave.draft.service.DraftStateMachineService;
import com.weave.draft.service.DraftUploadService;
import com.weave.model.model.dto.DraftPublishMessageDto;
import com.weave.model.util.CacheKeyUtil;
import com.weave.rabbitmq.util.MQUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class DraftServiceImpl extends ServiceImpl<DraftMapper, Draft> implements DraftService {

    private final DraftMapper draftMapper;
    private final DraftResourceMapper draftResourceMapper;
    private final DraftStateMachineService stateMachineService;
    private final DraftUploadService draftUploadService;
    private final MQUtil mqUtil;
    private final RedissonClient redissonClient;

    /** 草稿领取锁的前缀：锁存在即表示该草稿已被审核员领取 */
    private static final String CLAIM_LOCK_PREFIX = "draft:claim:";
    /** 领取锁持有 30 分钟，到期自动释放（防止审核员中途放弃导致草稿被永久占用） */
    private static final long CLAIM_LEASE_MINUTES = 30;

    /**
     * 保存草稿
     */
    @Override
    public Long saveDraft(Long userId, DraftDto draftDto) {
        // 查询用户当前拥有的（未归档）草稿数量
        long activeCount = draftMapper.selectCount(new LambdaQueryWrapper<Draft>()
                .eq(Draft::getUserId, userId)
                .ne(Draft::getStatus, DraftStatus.ARCHIVED));
        // 如果用户当前拥有未归档的草稿，则不允许保存新的草稿
        if (activeCount >= 1) {
            throw new BusinessException(DraftApiStatus.DRAFT_ALREADY_EXISTS);
        }
        List<String> resources = normalizeResources(draftDto.getResPath());
        // 直传对象落库前校验归属、存在性、大小与类型
        Map<String, FileObjectInfo> resourceInfos = draftUploadService.validateResources(userId, resources);
        // 保存文本内容
        Draft draft = Draft.builder()
                .userId(userId)
                .clubId(draftDto.getClubId())
                .title(draftDto.getTitle())
                .content(draftDto.getContent())
                .status(DraftStatus.DRAFT)
                .build();
        draftMapper.insert(draft);
        // 保存资源
        if (!CollectionUtils.isEmpty(resources)) {
            saveResources(draft.getDraftId(), resources, resourceInfos);
            // 标记为已被引用，清理任务不再处理
            draftUploadService.markReferenced(userId, resources, resourceInfos);
        }
        return draft.getDraftId();
    }

    /**
     * 更新草稿
     */
    @Override
    public void updateDraft(Long draftId, Long userId, DraftDto draftDto) {
        Draft draft = requireOwnedDraft(draftId, userId);
        // 审核中的草稿不允许修改
        if (draft.getStatus() == DraftStatus.PENDING) {
            throw new BusinessException(DraftApiStatus.PERMISSION_DENIED);
        }
        List<String> resources = normalizeResources(draftDto.getResPath());
        Map<String, FileObjectInfo> resourceInfos = draftUploadService.validateResources(userId, resources);
        List<String> oldResources = loadResources(draftId);

        draft.setTitle(draftDto.getTitle());
        draft.setContent(draftDto.getContent());
        draft.setClubId(draftDto.getClubId());
        // 被驳回后重新编辑，回到草稿状态
        if (draft.getStatus() == DraftStatus.REJECTED) {
            draft.setStatus(DraftStatus.DRAFT);
            draft.setReviewRemark(null);
        }
        draftMapper.updateById(draft);
        // 覆盖式更新资源
        replaceResources(draftId, resources, resourceInfos);
        draftUploadService.markReferenced(userId, resources, resourceInfos);
        // 未进入发布流程的草稿，被移除的资源退回待清理
        if (draft.getStatus() == DraftStatus.DRAFT || draft.getStatus() == DraftStatus.REJECTED) {
            List<String> removed = oldResources.stream()
                    .filter(path -> !resources.contains(path))
                    .toList();
            draftUploadService.markUnreferenced(userId, removed);
        }
    }

    /**
     * 删除草稿
     */
    @Override
    public void deleteDraft(Long draftId, Long userId) {
        Draft draft = requireOwnedDraft(draftId, userId);
        // 未进入发布流程的草稿，删除时把资源退回待清理
        if (draft.getStatus() == DraftStatus.DRAFT || draft.getStatus() == DraftStatus.REJECTED) {
            draftUploadService.markUnreferenced(userId, loadResources(draftId));
        }
        draftMapper.deleteById(draft.getDraftId());
        draftResourceMapper.selectByDraftId(draftId)
                .forEach(r -> draftResourceMapper.deleteById(r.getId()));
    }

    /**
     * 提交草稿审核
     */
    @Override
    public void submitForReview(Long draftId, Long userId) {
        Draft draft = requireOwnedDraft(draftId, userId);
        DraftStatus newStatus = stateMachineService.sendEvent(draft, DraftStateEvent.SUBMIT);
        draft.setStatus(newStatus);
        draftMapper.updateById(draft);
    }

    /**
     * 审核通过
     */
    @Override
    public void approve(Long draftId, Long reviewerId, String remark) {
        Draft draft = requireDraft(draftId);
        DraftStatus newStatus = stateMachineService.sendEvent(draft, DraftStateEvent.APPROVE);
        draft.setStatus(newStatus);
        draft.setReviewerId(reviewerId);
        draft.setReviewRemark(remark);
        draftMapper.updateById(draft);
        // 释放领取锁，避免草稿重回待审核时被这条残留的锁挡住（锁由其他线程持有，需强制释放）
        getClaimLock(draft.getDraftId()).forceUnlock();
        // 发送发布消息给 post-service
        sendPublishMessage(draft);
    }

    /**
     * 审核拒绝
     */
    @Override
    public void reject(Long draftId, Long reviewerId, String remark) {
        Draft draft = requireDraft(draftId);
        DraftStatus newStatus = stateMachineService.sendEvent(draft, DraftStateEvent.REJECT);
        draft.setStatus(newStatus);
        draft.setReviewerId(reviewerId);
        draft.setReviewRemark(remark);
        draftMapper.updateById(draft);
        // 释放领取锁，允许该草稿重新进入领取流程（锁由其他线程持有，需强制释放）
        getClaimLock(draft.getDraftId()).forceUnlock();
    }

    /**
     * 处理发布结果
     */
    @Override
    public void handlePublishResult(Long draftId, Long postId) {
        Draft draft = draftMapper.selectById(draftId);
        if (draft == null) {
            log.warn("收到发布回执但草稿不存在: draftId={}", draftId);
            return;
        }
        // 已归档则忽略
        if (draft.getStatus() == DraftStatus.ARCHIVED) {
            return;
        }
        draft.setPublishedPostId(postId);
        draft.setStatus(DraftStatus.ARCHIVED);
        draftMapper.updateById(draft);
        log.info("草稿发布成功已归档: draftId={}, postId={}", draftId, postId);
        // TODO: 通知用户
    }

    /**
     * 获取草稿详情
     */
    @Override
    public DraftVo getDraftDetail(Long userId) {
        // 查询该用户当前草稿（查询条件在 Service 层构建）
        Draft draft = draftMapper.selectOne(new LambdaQueryWrapper<Draft>()
                .eq(Draft::getUserId, userId)
                .eq(Draft::getStatus, DraftStatus.DRAFT));
        return toVo(draft, loadResources(draft.getDraftId()));
    }

    /**
     * 拉取一条待审核的帖子
     * <p>
     * 只用 Redisson 锁实现抢占式领取：按提交时间升序扫描待审核帖子，逐条尝试加锁，
     * 锁本身即代表"该草稿已被某个审核员领取"，持有 30 分钟后自动释放，
     * 避免审核员中途离开导致草稿被永久占用。
     */
    @Override
    public DraftVo claimPendingDraft(Long reviewerId) {
        // 按提交时间升序扫描待审核帖子，谁先抢到锁谁领取
        List<Draft> pending = draftMapper.selectList(new LambdaQueryWrapper<Draft>()
                .eq(Draft::getStatus, DraftStatus.PENDING)
                .orderByAsc(Draft::getUpdatedTime));
        for (Draft draft : pending) {
            RLock claimLock = getClaimLock(draft.getDraftId());
            try {
                // 不等待、持有 30 分钟：拿不到说明已被其他审核员领走，继续看下一条
                if (!claimLock.tryLock(0, CLAIM_LEASE_MINUTES, TimeUnit.MINUTES)) {
                    continue;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException(DraftApiStatus.SYSTEM_ERROR);
            }
            log.info("审核员 {} 拉取待审核帖子成功: draftId={}", reviewerId, draft.getDraftId());
            return toVo(draft, loadResources(draft.getDraftId()));
        }
        // 没有可领取的待审核帖子
        log.info("审核员 {} 尝试拉取待审核帖子，但当前无可用帖子", reviewerId);
        throw new BusinessException(DraftApiStatus.NO_PENDING_DRAFT);
    }

    /**
     * 草稿的领取锁，锁存在即表示该草稿已被审核员领取
     */
    private RLock getClaimLock(Long draftId) {
        return redissonClient.getLock(CacheKeyUtil.buildLockKey(CLAIM_LOCK_PREFIX + draftId));
    }

    /**
     * 根据ID获取草稿，如果不存在则抛出异常
     */
    private Draft requireDraft(Long draftId) {
        Draft draft = draftMapper.selectById(draftId);
        if (draft == null) {
            throw new BusinessException(DraftApiStatus.DRAFT_NOT_FOUND);
        }
        return draft;
    }

    /**
     * 根据ID获取草稿，如果不存在则抛出异常
     */
    private Draft requireOwnedDraft(Long draftId, Long userId) {
        Draft draft = requireDraft(draftId);
        if (!draft.getUserId().equals(userId)) {
            throw new BusinessException(DraftApiStatus.PERMISSION_DENIED);
        }
        return draft;
    }

    /**
     * 保存草稿资源
     */
    private void saveResources(Long draftId, List<String> resPaths, Map<String, FileObjectInfo> resInfos) {
        for (String path : resPaths) {
            FileObjectInfo info = resInfos == null ? null : resInfos.get(path);
            DraftResource resource = DraftResource.builder()
                    .draftId(draftId)
                    .resourcePath(path)
                    .fileSize(info == null ? null : info.size())
                    .contentType(info == null ? null : info.contentType())
                    .build();
            draftResourceMapper.insert(resource);
        }
    }

    /**
     * 替换草稿资源
     */
    private void replaceResources(Long draftId, List<String> resources, Map<String, FileObjectInfo> resourceInfos) {
        draftResourceMapper.selectByDraftId(draftId)
                .forEach(r -> draftResourceMapper.deleteById(r.getId()));
        saveResources(draftId, resources, resourceInfos);
    }

    /**
     * 过滤空路径
     */
    private List<String> normalizeResources(List<String> resources) {
        if (CollectionUtils.isEmpty(resources)) {
            return List.of();
        }
        return resources.stream()
                .filter(StringUtils::hasText)
                .toList();
    }

    /**
     * 加载草稿资源
     */
    private List<String> loadResources(Long draftId) {
        return draftResourceMapper.selectByDraftId(draftId).stream()
                .map(DraftResource::getResourcePath)
                .collect(Collectors.toList());
    }

    /**
     * 发送草稿发布消息
     */
    private void sendPublishMessage(Draft draft) {
        DraftPublishMessageDto message = DraftPublishMessageDto.builder()
                .draftId(draft.getDraftId())
                .userId(draft.getUserId())
                .clubId(draft.getClubId())
                .title(draft.getTitle())
                .content(draft.getContent())
                .resources(loadResources(draft.getDraftId()))
                .build();
        log.info("发送草稿发布消息: draftId={}, userId={}", draft.getDraftId(), draft.getUserId());
        mqUtil.sendDraftPublish(message);
    }

    /**
     * 转换为草稿VO
     */
    private DraftVo toVo(Draft draft, List<String> resources) {
        return DraftVo.builder()
                .draftId(draft.getDraftId())
                .userId(draft.getUserId())
                .clubId(draft.getClubId())
                .title(draft.getTitle())
                .content(draft.getContent())
                .status(draft.getStatus())
                .reviewRemark(draft.getReviewRemark())
                .publishedPostId(draft.getPublishedPostId())
                .resources(resources)
                .createdTime(draft.getCreatedTime())
                .updatedTime(draft.getUpdatedTime())
                .build();
    }
}
