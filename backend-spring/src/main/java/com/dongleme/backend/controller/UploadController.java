package com.dongleme.backend.controller;

import com.dongleme.backend.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/**
 * 聊天图片上传：只接受常见图片格式，文件名由服务端生成，避免路径穿越。
 */
@RestController
@RequestMapping("/api/uploads")
public class UploadController {

    private static final int THUMB_MAX = 640;

    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif");

    private final Path uploadDir;

    public UploadController(@Value("${app.upload.dir:uploads}") String dir) {
        this.uploadDir = Paths.get(dir).toAbsolutePath().normalize();
    }

    @PostMapping("/image")
    public Map<String, Object> uploadImage(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("请选择图片");
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        String extension = EXTENSIONS.get(contentType);
        if (extension == null) {
            throw ApiException.badRequest("仅支持 JPG、PNG、WebP、GIF 图片");
        }
        if (file.getSize() > 5 * 1024 * 1024) {
            throw ApiException.badRequest("图片不能超过 5MB");
        }

        try {
            byte[] bytes = file.getBytes();
            // 内容寻址：同一张图片只存一份，文件名即内容哈希，可长期缓存
            String name = sha256(bytes) + extension;
            Files.createDirectories(uploadDir);
            Path target = uploadDir.resolve(name);
            if (!Files.exists(target)) {
                Files.write(target, bytes);
            }
            writeThumbnail(bytes, name);
            return Map.of("url", "/uploads/" + name);
        } catch (IOException error) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "图片保存失败");
        }
    }

    /**
     * 生成聊天气泡用的 640px 缩略图；GIF 保留动图、WebP 无法用 ImageIO 解码，直接跳过。
     * 缩略图与原图同目录，命名为「原文件名_thumb.jpg」，失败不影响上传。
     */
    private void writeThumbnail(byte[] bytes, String originalName) {
        if (originalName.endsWith(".gif")) {
            return;
        }
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                return;
            }
            int width = source.getWidth();
            int height = source.getHeight();
            double scale = Math.min(1.0, (double) THUMB_MAX / Math.max(width, height));
            int thumbWidth = Math.max(1, (int) Math.round(width * scale));
            int thumbHeight = Math.max(1, (int) Math.round(height * scale));

            BufferedImage thumb = new BufferedImage(thumbWidth, thumbHeight, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = thumb.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            // PNG 透明区域转 JPEG 时需要白色底，避免变黑
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, thumbWidth, thumbHeight);
            graphics.drawImage(source, 0, 0, thumbWidth, thumbHeight, null);
            graphics.dispose();

            String baseName = originalName.substring(0, originalName.lastIndexOf('.'));
            Path thumbPath = uploadDir.resolve(baseName + "_thumb.jpg");
            if (!Files.exists(thumbPath)) {
                ImageIO.write(thumb, "jpg", thumbPath.toFile());
            }
        } catch (Exception ignored) {
            // 缩略图失败时客户端会自动回退到原图
        }
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (Exception error) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "图片处理失败");
        }
    }
}
