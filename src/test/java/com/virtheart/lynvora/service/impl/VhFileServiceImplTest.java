package com.virtheart.lynvora.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.config.OSSProperties;
import com.virtheart.lynvora.core.exception.BizException;
import com.virtheart.lynvora.core.oss.FileTemplate;
import com.virtheart.lynvora.entity.VhFile;
import com.virtheart.lynvora.entity.vo.FileVO;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 上传编排的单元层：不连对象存储、不起 Spring 上下文，只验我们这一层的规则。
 */
class VhFileServiceImplTest {

    private static final String BUCKET = "vh-lynvora";

    private FileTemplate fileTemplate;

    private VhFileServiceImpl service;

    @BeforeEach
    void setUp() {
        fileTemplate = mock(FileTemplate.class);
        OSSProperties properties = new OSSProperties();
        properties.setBucketName(BUCKET);
        service = spy(new VhFileServiceImpl(fileTemplate, properties));
        // MP 的 save/getById 要打到数据库，这一层用桩替掉，被测的仍是真实方法体
        doAnswer(invocation -> {
            ((VhFile) invocation.getArgument(0)).setId(9000000000000000001L);
            return true;
        }).when(service).save(any(VhFile.class));
        doReturn(true).when(service).removeById(anyLong());
    }

    private MockMultipartFile png(String name) {
        return new MockMultipartFile("file", name, "image/png", new byte[] {1, 2, 3});
    }

    @Test
    @DisplayName("上传：对象名是 scene/yyyyMM/32位随机名.ext，且走带 size 的 5 参重载")
    void uploadBuildsServerSideKeyAndRecords() throws Exception {
        when(fileTemplate.getObjectURL(eq(BUCKET), anyString(), any())).thenReturn("https://oss/x?sig=1");

        FileVO vo;
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(777L);
            vo = service.upload(png("我的照片.PNG"), "avatar");
        }

        String month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        assertThat(vo.scene()).isEqualTo("avatar");
        assertThat(vo.fileSize()).isEqualTo(3L);
        // MIME 取自扩展名白名单，不是客户端声明的 Content-Type
        assertThat(vo.type()).isEqualTo("image/png");
        assertThat(vo.original()).isEqualTo("我的照片.PNG");
        assertThat(vo.url()).isEqualTo("https://oss/x?sig=1");

        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(fileTemplate).putObject(eq(BUCKET), captor.capture(), any(InputStream.class), eq(3L),
            eq("image/png"));
        assertThat(captor.getValue()).matches("^avatar/" + month + "/[0-9a-f]{32}\\.png$");
        // url 用的对象名与写入的完全一致，不会出现写 A 读 B
        verify(fileTemplate).getObjectURL(eq(BUCKET), eq(captor.getValue()), eq(1));
    }

    @Test
    @DisplayName("scene 缺省是 common，非法 scene 一律 400 且不碰存储")
    void rejectsIllegalScene() throws Exception {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(777L);

            FileVO vo = service.upload(png("a.png"), null);
            assertThat(vo.scene()).isEqualTo("common");

            for (String bad : new String[] {"../etc", "Avatar", "_probe", "a".repeat(33), "带中文"}) {
                assertThatThrownBy(() -> service.upload(png("a.png"), bad)).isInstanceOf(BizException.class)
                    .hasMessageContaining("场景码");
            }
        }
        verify(fileTemplate, org.mockito.Mockito.atLeastOnce())
            .putObject(eq(BUCKET), anyString(), any(InputStream.class), anyLong(), anyString());
    }

    @Test
    @DisplayName("扩展名：白名单外、svg、缺扩展名都拒绝，且不产生对象")
    void rejectsUnsupportedExtensions() throws Exception {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(777L);

            assertThatThrownBy(() -> service.upload(png("x.svg"), "avatar")).isInstanceOf(BizException.class)
                .hasMessageContaining("不支持的文件类型");
            assertThatThrownBy(() -> service.upload(png("x.exe"), "avatar")).isInstanceOf(BizException.class)
                .hasMessageContaining("不支持的文件类型");
            assertThatThrownBy(() -> service.upload(png("noext"), "avatar")).isInstanceOf(BizException.class)
                .hasMessageContaining("缺少扩展名");
            assertThatThrownBy(() -> service.upload(new MockMultipartFile("file", "a.png", "image/png", new byte[0]),
                "avatar")).isInstanceOf(BizException.class).hasMessageContaining("请选择文件");
        }
        verify(fileTemplate, never()).putObject(anyString(), anyString(), any(InputStream.class), anyLong(),
            anyString());
    }

    @Test
    @DisplayName("存储写入失败：不写台账，把原因翻成可读的 502")
    void uploadFailureDoesNotRecord() throws Exception {
        doThrow(new IllegalStateException("boom")).when(fileTemplate)
            .putObject(anyString(), anyString(), any(InputStream.class), anyLong(), anyString());

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(777L);
            assertThatThrownBy(() -> service.upload(png("a.png"), "avatar")).isInstanceOf(BizException.class)
                .hasMessage("文件上传失败，请稍后重试");
        }
        verify(service, never()).save(any(VhFile.class));
    }

    @Test
    @DisplayName("台账写不进去时把已进桶的对象回收，不留孤儿")
    void recordFailureCleansObject() throws Exception {
        doThrow(new IllegalStateException("db down")).when(service).save(any(VhFile.class));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(777L);
            assertThatThrownBy(() -> service.upload(png("a.png"), "avatar")).isInstanceOf(IllegalStateException.class);
        }
        verify(fileTemplate).removeObject(eq(BUCKET), anyString());
    }

    @Test
    @DisplayName("按 id 取：不存在 404，存在则换一条新链接")
    void infoResolvesFreshUrl() throws Exception {
        VhFile row = new VhFile();
        row.setId(1L);
        row.setScene("avatar");
        row.setObjectKey("avatar/202610/abc.png");
        row.setOriginal("a.png");
        row.setType("image/png");
        row.setFileSize(3L);
        doReturn(row).when(service).getById(1L);
        when(fileTemplate.getObjectURL(BUCKET, "avatar/202610/abc.png", 1)).thenReturn("https://oss/fresh");

        assertThat(service.info(1L).url()).isEqualTo("https://oss/fresh");

        doReturn((VhFile) null).when(service).getById(2L);
        assertThatThrownBy(() -> service.info(2L)).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("删除：先删对象成功再逻辑删行；对象删不掉就不动行")
    void removeDeletesObjectFirst() throws Exception {
        VhFile row = new VhFile();
        row.setId(5L);
        row.setObjectKey("avatar/202610/abc.png");
        doReturn(row).when(service).getById(5L);

        service.remove(5L);
        verify(fileTemplate).removeObject(BUCKET, "avatar/202610/abc.png");
        verify(service).removeById(5L);

        VhFile failing = new VhFile();
        failing.setId(6L);
        failing.setObjectKey("avatar/202610/def.png");
        doReturn(failing).when(service).getById(6L);
        doThrow(new IllegalStateException("boom")).when(fileTemplate).removeObject(BUCKET, "avatar/202610/def.png");
        assertThatThrownBy(() -> service.remove(6L)).isInstanceOf(BizException.class).hasMessage("文件删除失败，请稍后重试");
        verify(service, never()).removeById(6L);
    }

    @Test
    @DisplayName("空对象名不出畸形链接——头像还没设时就是这个分支")
    void renderUrlSkipsBlankKey() {
        assertThat(service.renderUrl(null, 1)).isNull();
        assertThat(service.renderUrl("  ", 1)).isNull();
        verify(fileTemplate, never()).getObjectURL(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("有效期由调用方给，但只能 1-7 天：模块粒度是天，SigV4 上限 7 天")
    void renderUrlHonoursExpiresAndBoundsIt() {
        when(fileTemplate.getObjectURL(BUCKET, "avatar/202610/abc.png", 3)).thenReturn("https://oss/3d");
        assertThat(service.renderUrl("avatar/202610/abc.png", 3)).isEqualTo("https://oss/3d");

        for (Integer bad : new Integer[] {null, 0, -1, 8}) {
            assertThatThrownBy(() -> service.renderUrl("avatar/202610/abc.png", bad))
                .isInstanceOf(BizException.class).hasMessageContaining("1 到 7 天");
        }
    }
}
