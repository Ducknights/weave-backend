package com.weave.file.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.file.service.FileUrlService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 读 URL 接口的契约测试：**有效期不可由客户端指定**。
 * <p>
 * 除了"参数没绑上去"这一点，还顺带验证老前端继续传 {@code expiry} 不会被打回 400
 * —— 忽略未知字段与 Spring Boot 默认行为一致（{@code FAIL_ON_UNKNOWN_PROPERTIES=false}）。
 */
class FileUrlControllerTest {

    private static final String KEY = "res/1001/202412/6f1c2d9e.jpg";

    private FileUrlService fileUrlService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        fileUrlService = mock(FileUrlService.class);
        when(fileUrlService.getUrl(KEY)).thenReturn("http://signed");
        when(fileUrlService.getUrls(anyList())).thenReturn(java.util.Map.of(KEY, "http://signed"));

        ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mvc = MockMvcBuilders
                .standaloneSetup(new FileUrlController(fileUrlService))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .build();
    }

    @Test
    @DisplayName("GET：客户端传 expiry 被忽略，始终用服务端固定有效期")
    void clientExpiryIsIgnoredOnSingle() throws Exception {
        mvc.perform(get("/api/file/url").param("key", KEY).param("expiry", "999999"))
                .andExpect(status().isOk());

        // 接口签名里已经没有 expiry，客户端传什么都到不了服务层
        verify(fileUrlService).getUrl(KEY);
        verifyNoMoreInteractions(fileUrlService);
    }

    @Test
    @DisplayName("POST：老前端继续传 expiry 不会 400，也不会传进服务层")
    void clientExpiryIsIgnoredOnBatch() throws Exception {
        mvc.perform(post("/api/file/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keys\":[\"" + KEY + "\"],\"expiry\":999999}"))
                .andExpect(status().isOk());

        verify(fileUrlService).getUrls(List.of(KEY));
        verifyNoMoreInteractions(fileUrlService);
    }
}