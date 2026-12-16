package io.github.alwaysbeginner.aiservicekit.stream;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final StreamingChatService service;

    public ChatController(StreamingChatService service) {
        this.service = service;
    }

    /**
     * {@code curl -N 'http://localhost:8080/api/chat/stream?prompt=黄疸怎么办'}
     * <p>{@code -N} 是关掉 curl 自己的缓冲，不然看不到逐块输出。</p>
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestParam(defaultValue = "你好") String prompt) {
        return service.chat(prompt);
    }
}
