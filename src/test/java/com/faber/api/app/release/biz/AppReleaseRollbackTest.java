package com.faber.api.app.release.biz;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.faber.api.app.app.biz.ApkBiz;
import com.faber.api.app.app.entity.Apk;
import com.faber.api.app.release.AppReleaseConstants;
import com.faber.api.app.release.entity.AppRelease;
import com.faber.api.app.release.mapper.AppReleaseMapper;
import com.faber.api.base.telemetry.biz.TelemetryAppBiz;
import com.faber.api.base.telemetry.entity.TelemetryApp;
import com.faber.api.base.telemetry.mapper.ClientErrorEventMapper;
import com.faber.api.base.telemetry.mapper.TelemetryAppMapper;
import com.faber.core.context.BaseContextHandler;
import com.faber.core.exception.BuzzException;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppReleaseRollbackTest {
    private final AppReleaseBiz biz = spy(new AppReleaseBiz());
    private final AppReleaseMapper releases = mock(AppReleaseMapper.class);

    private AppRelease published(long id) {
        var release = new AppRelease();
        release.setId(id);
        release.setAppId(10);
        release.setStatus(AppReleaseConstants.STATUS_PUBLISHED);
        release.setAutoRollback(true);
        release.setRollbackErrorThreshold(2);
        return release;
    }

    @BeforeEach
    void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "release"), AppRelease.class);
        ReflectionTestUtils.setField(biz, "baseMapper", releases);
        doAnswer(call -> new LambdaQueryChainWrapper<>(releases)).when(biz).lambdaQuery();
        biz.apkBiz = mock(ApkBiz.class);
        var app = new Apk();
        app.setShortCode("test");
        when(biz.apkBiz.getById(10)).thenReturn(app);
        biz.telemetryAppBiz = mock(TelemetryAppBiz.class);
        var telemetry = mock(TelemetryAppMapper.class);
        when(biz.telemetryAppBiz.lambdaQuery()).thenAnswer(call -> new LambdaQueryChainWrapper<>(telemetry));
        var mobile = new TelemetryApp();
        mobile.setId(42L);
        when(telemetry.selectOne(any())).thenReturn(mobile);
        biz.clientErrorEventMapper = mock(ClientErrorEventMapper.class);
    }

    @Test
    void automaticRollbackRequiresPublishedAndEnabledAndOnlyUpdatesStateAndAudit() {
        when(releases.selectList(any())).thenReturn(List.of(published(1)));
        when(biz.clientErrorEventMapper.selectCount(any())).thenReturn(2L);
        // 其他实例已完成撤回，条件更新零行。
        biz.checkAutoRollback();
        var guard = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(releases).update(isNull(), guard.capture());
        var update = guard.getValue();
        var where = update.getSqlSegment();
        assertTrue(where.contains("id =") && where.contains("status =") && where.contains("auto_rollback ="));
        assertTrue(update.getParamNameValuePairs().containsValue(AppReleaseConstants.STATUS_PUBLISHED));
        assertTrue(update.getParamNameValuePairs().containsValue(true));
        assertTrue(update.getParamNameValuePairs().containsValue(AppReleaseConstants.STATUS_REVOKED));
        assertTrue(update.getSqlSet().contains("upd_time"));
        assertFalse(update.getSqlSet().contains("version_code"));
        verify(releases, never()).updateById(any(AppRelease.class));
    }

    @Test
    void oneBadReleaseDoesNotBlockLaterVersionsAndBelowThresholdIsSkipped() {
        when(releases.selectList(any())).thenReturn(List.of(published(1), published(2), published(3)));
        when(biz.clientErrorEventMapper.selectCount(any())).thenThrow(new IllegalStateException("count failed"))
                .thenReturn(1L, 2L);
        when(releases.update(isNull(), any())).thenReturn(1);
        biz.checkAutoRollback();
        verify(biz.clientErrorEventMapper, times(3)).selectCount(any());
        verify(releases).update(isNull(), any());
    }

    @Test
    void manualRevokeStillReportsAConflictAndKeepsOperatorAudit() {
        when(releases.selectById(1L)).thenReturn(published(1));
        try {
            BaseContextHandler.useAdmin();
            assertThrows(BuzzException.class, () -> biz.revoke(1L));
            var guard = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
            verify(releases).update(isNull(), guard.capture());
            assertFalse(guard.getValue().getSqlSegment().contains("auto_rollback"));
            assertTrue(guard.getValue().getSqlSet().contains("upd_user"));
        } finally {
            BaseContextHandler.remove();
        }
    }
}
