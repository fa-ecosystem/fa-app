package com.faber.api.app.app.biz;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.faber.api.app.app.entity.Apk;
import com.faber.api.app.app.entity.ApkVersion;
import com.faber.api.app.app.mapper.ApkMapper;
import com.faber.api.base.admin.biz.FileSaveBiz;
import com.faber.api.base.admin.entity.FileSave;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApkBizTest {
    @Test
    void firstAndSubsequentVersionsLeavePrimaryKeyToDatabase() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Apk.class);
        ApkMapper mapper = mock(ApkMapper.class);
        ApkBiz biz = spy(new ApkBiz());
        ReflectionTestUtils.setField(biz, "baseMapper", mapper);
        doAnswer(call -> new LambdaQueryChainWrapper<>(mapper)).when(biz).lambdaQuery();
        biz.fileSaveBiz = mock(FileSaveBiz.class);
        biz.apkVersionBiz = mock(ApkVersionBiz.class);
        FileSave file = new FileSave();
        file.setSize(100L);
        when(biz.fileSaveBiz.getById(anyString())).thenReturn(file);
        when(mapper.insert(any(Apk.class))).thenAnswer(call -> {
            call.getArgument(0, Apk.class).setId(7);
            return 1;
        });
        when(mapper.updateById(any(Apk.class))).thenReturn(1);
        when(biz.apkVersionBiz.save(any(ApkVersion.class))).thenReturn(true);

        Apk first = upload(43);
        doReturn(null, first).when(biz).getApkByApplicationId(first.getApplicationId());
        biz.create(first);
        biz.create(upload(44));

        var versions = ArgumentCaptor.forClass(ApkVersion.class);
        verify(biz.apkVersionBiz, times(2)).save(versions.capture());
        long code = 43;
        for (ApkVersion version : versions.getAllValues()) {
            assertNull(version.getId(), "应用主键不能作为版本主键");
            assertEquals(7, version.getAppId());
            assertEquals(code, version.getVersionCode());
            assertEquals("file-" + code, version.getFileId());
            assertEquals(100L, version.getSize());
            assertFalse(version.getForceUpdate());
            code++;
        }
    }

    private Apk upload(long code) {
        Apk apk = new Apk();
        apk.setApplicationId("com.example.app");
        apk.setShortCode("test");
        apk.setName("Test");
        apk.setVersionCode(code);
        apk.setVersionName("0.0." + code);
        apk.setFileId("file-" + code);
        apk.setIconId("icon");
        return apk;
    }
}
