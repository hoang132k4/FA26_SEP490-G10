package com.jeps.common.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.view.RedirectView;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@ControllerAdvice
public class UploadLimitAdvice {
    private static final String MESSAGE = "Tệp tải lên vượt giới hạn. Mỗi tệp tối đa 50 MB, tổng dung lượng mỗi lần gửi tối đa 60 MB.";

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Object tooLarge(HttpServletRequest request, RedirectAttributes redirect) {
        String accept = request.getHeader("Accept");
        if ("XMLHttpRequest".equalsIgnoreCase(request.getHeader("X-Requested-With"))
                || (accept != null && accept.toLowerCase(Locale.ROOT).contains("json"))) {
            return ResponseEntity.status(413).contentType(MediaType.APPLICATION_JSON).body(Map.of("message", MESSAGE));
        }

        redirect.addFlashAttribute("errorMessage", MESSAGE);
        String path = previousPath(request);
        return new RedirectView(path != null ? path : fallback(request), true);
    }

    private String previousPath(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer == null) return null;
        try {
            URI uri = URI.create(referer);
            if (uri.isAbsolute() || uri.getRawAuthority() != null) {
                int port = uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
                if (!request.getScheme().equalsIgnoreCase(uri.getScheme())
                        || !request.getServerName().equalsIgnoreCase(uri.getHost())
                        || port != request.getServerPort()) return null;
            }
            String path = uri.getRawPath();
            String context = request.getContextPath();
            if (path == null || !path.startsWith(context + "/") || path.startsWith(context + "//")
                    || !path.equals(uri.getPath()) || !path.equals(uri.normalize().getRawPath())) return null;
            return path.substring(context.length());
        } catch (IllegalArgumentException invalidReferer) {
            return null;
        }
    }

    private String fallback(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        for (String base : List.of("/manager/questions", "/manager/exams", "/manager/courses", "/manager/lessons", "/profile")) {
            if (path.equals(base) || path.startsWith(base + "/")) return base;
        }
        return "/";
    }
}
