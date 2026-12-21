package com.howe.pregnancy.service.impl;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.howe.common.storage.StorageService;
import com.howe.common.utils.http.RemoteFileGuard;
import com.howe.pregnancy.mapper.PregBagMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * 事务提交后异步转存电商公开主图，失败仍可使用原地址。用户上传文件始终由私有文件服务管理。
 *
 * @author howe
 */
@Slf4j
@Component
class BagProductImages {

    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final StorageService storage;
    private final PregBagMapper mapper;
    private final Executor executor;

    /** 主图转存事件。 */
    record Copy(Long itemId, String url) {
    }

    /** 注入现有存储与共享任务执行器。 */
    BagProductImages(StorageService storage, PregBagMapper mapper,
                     @Qualifier("threadPoolTaskExecutor") Executor executor) {
        this.storage = storage;
        this.mapper = mapper;
        this.executor = executor;
    }

    /** 仅允许已知的电商图片 CDN。 */
    static String allowedUrl(String input) {
        String url = BagShare.https(input);
        if (url == null) {
            return null;
        }
        String host = URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return host.matches("[a-z0-9.-]+\\.(alicdn|360buyimg|pddpic)\\.com") ? url : null;
    }

    /** 仅异步处理支持的图片。 */
    @TransactionalEventListener
    public void schedule(Copy event) {
        if (allowedUrl(event.url()) != null) {
            executor.execute(() -> copy(event));
        }
    }

    /** 限制公网、重定向、响应体与文件格式。并发改图或删除时清除未采用的副本。 */
    private void copy(Copy event) {
        try {
            if (!"r2".equalsIgnoreCase(storage.getType())) {
                return;
            }
            URI uri = RemoteFileGuard.validate(event.url());
            byte[] bytes;
            try (HttpResponse response = HttpRequest.get(uri.toString()).disableCookie()
                    .setFollowRedirects(false).timeout(4500).executeAsync()) {
                if (response.getStatus() != 200) {
                    return;
                }
                bytes = response.bodyStream().readNBytes(MAX_BYTES + 1);
            }
            String type = type(bytes);
            if (type == null) {
                return;
            }
            String key = "pregnancy/bag/" + IdUtil.fastSimpleUUID() + "." + type;
            String url = storage.store(key, () -> IoUtil.toStream(bytes), bytes.length, "image/" + type);
            if (url == null || !url.startsWith("https://") || url.length() > 2048
                    || mapper.replaceProductImage(event.itemId(), event.url(), url) == 0) {
                storage.remove(key);
            }
        } catch (RuntimeException | IOException e) {
            log.warn("待产包主图转存失败，物品 {}，原因 {}", event.itemId(), e.getClass().getSimpleName());
        }
    }

    /** 通过文件头限制可公开存储的图片类型。 */
    private String type(byte[] bytes) {
        if (bytes.length < 12 || bytes.length > MAX_BYTES) {
            return null;
        }
        if (bytes[0] == -1 && bytes[1] == -40 && bytes[2] == -1) {
            return "jpeg";
        }
        if (bytes[0] == -119 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && bytes[4] == 13 && bytes[5] == 10 && bytes[6] == 26 && bytes[7] == 10) {
            return "png";
        }
        return bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P' ? "webp" : null;
    }
}
