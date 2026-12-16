package io.github.alwaysbeginner.aiservicekit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端地过一遍三个 HTTP 接口，确认单元测试之外的接线也对：
 * 状态码、响应头、SSE 的内容类型、异步请求真的启动了。
 *
 * <p>限流换成内存实现，所以这个测试不需要 Redis；max-tokens 压到 4，
 * 假模型 8 个字就说完了，SSE 那个用例不到 200ms。</p>
 */
@SpringBootTest(properties = {
        "demo.rate-limit.store=memory",
        "demo.stream.max-tokens=4"
})
@AutoConfigureMockMvc
class WebLayerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theEleventhLoginFromOneAccountGets429WithRetryAfter() throws Exception {
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(login("18800000000")).andExpect(status().isOk());
        }

        mockMvc.perform(login("18800000000"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.rejectedBy").value("account"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void theLoginEndpointFallsThroughToTheHandlerWhenUnderTheLimit() throws Exception {
        mockMvc.perform(login("18900000000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.steps").value(2));
    }

    @Test
    void theTagEndpointBucketsEverySuggestion() throws Exception {
        mockMvc.perform(post("/api/tags/match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceIds":["E_001","M_001"],
                                 "suggestions":[
                                   {"name":"肚子胀","confidence":0.92,"evidenceIds":["M_001"]},
                                   {"name":"脐带护理","confidence":0.99,"evidenceIds":["E_999"]}
                                 ]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched").value(1))
                .andExpect(jsonPath("$.rejected").value(1))
                .andExpect(jsonPath("$.results[0].resolvedTo").value("肠胀气"))
                .andExpect(jsonPath("$.results[0].status").value("MATCHED"))
                .andExpect(jsonPath("$.results[1].status").value("REJECTED"));
    }

    @Test
    void theChatEndpointStartsAnSseResponseAndFinishes() throws Exception {
        MvcResult started = mockMvc.perform(get("/api/chat/stream").param("prompt", "你好"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andExpect(content().string(containsString("event:start")))
                .andExpect(content().string(containsString("event:delta")))
                .andExpect(content().string(containsString("event:done")));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder login(
            String username) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"x\"}");
    }
}
