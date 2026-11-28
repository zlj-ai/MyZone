package com.myzone.service;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;

/**
 * MIME 类型与分类工具。
 */
public final class MimeUtil {

    private MimeUtil() {
    }

    /** 根据文件名推断 MIME 类型(Spring 内置 mime.types 表)。 */
    public static String detect(String filename) {
        return MediaTypeFactory.getMediaType(filename).map(MediaType::toString).orElse(null);
    }

    /** 分类:IMAGE / VIDEO / AUDIO / DOCUMENT / OTHER。 */
    public static String categoryOf(String mime, String filename) {
        if (mime != null) {
            String m = mime.toLowerCase();
            if (m.startsWith("image/")) {
                return "IMAGE";
            }
            if (m.startsWith("video/")) {
                return "VIDEO";
            }
            if (m.startsWith("audio/")) {
                return "AUDIO";
            }
            if (m.startsWith("text/") || m.contains("pdf") || m.contains("officedocument")
                    || m.contains("msword") || m.contains("ms-excel") || m.contains("ms-powerpoint")
                    || m.contains("json") || m.contains("xml")) {
                return "DOCUMENT";
            }
        }
        return "OTHER";
    }
}
