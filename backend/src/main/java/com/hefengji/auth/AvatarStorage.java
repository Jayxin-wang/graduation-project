package com.hefengji.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * 头像文件持久化：只接收可解码的小型 JPEG/PNG，重新裁成 256×256 JPEG。
 * 数据库保存短地址，图片保存到配置目录；浏览器缓存清空不会删除已保存的头像。
 * 文件名由服务端随机生成，既不采用上传文件名，也不允许客户端传入磁盘路径。
 */
@Service
public class AvatarStorage {
    public static final String URL_PREFIX = "/api/avatars/";
    private final Path directory;

    public AvatarStorage(@Value("${app.profile.avatar-directory:./data/avatars}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    /** 验证图片格式、字节数和像素数后保存，返回可以在前台直接显示的相对 URL。 */
    public String store(String dataUrl) {
        byte[] bytes;
        try {
            String[] parts = dataUrl.split(",", 2);
            if (parts.length != 2 || !Set.of("data:image/jpeg;base64", "data:image/png;base64").contains(parts[0])) {
                throw invalidImage();
            }
            bytes = Base64.getDecoder().decode(parts[1]);
            if (bytes.length == 0 || bytes.length > 256 * 1024) throw invalidImage();
        } catch (IllegalArgumentException error) {
            throw invalidImage();
        }

        BufferedImage decoded;
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage();
            var reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                // 解码前限制像素数量，不能只相信客户端声明的文件类型或前端压缩结果。
                if (!Set.of("jpeg", "png").contains(format) || width < 1 || height < 1
                        || width > 1024 || height > 1024) throw invalidImage();
                decoded = reader.read(0);
            } finally { reader.dispose(); }
        } catch (IOException error) { throw invalidImage(); }

        var image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 256, 256);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int edge = Math.min(decoded.getWidth(), decoded.getHeight());
            int x = (decoded.getWidth() - edge) / 2, y = (decoded.getHeight() - edge) / 2;
            graphics.drawImage(decoded, 0, 0, 256, 256, x, y, x + edge, y + edge, null);
        } finally { graphics.dispose(); }

        String filename = UUID.randomUUID() + ".jpg";
        Path target = directory.resolve(filename);
        try {
            Files.createDirectories(directory);
            var output = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "jpeg", output)) throw new IOException("JPEG writer unavailable");
            Files.write(target, output.toByteArray(), StandardOpenOption.CREATE_NEW);
            return URL_PREFIX + filename;
        } catch (IOException error) {
            remove(URL_PREFIX + filename);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "头像保存失败，请稍后重试");
        }
    }

    /** 只允许读取本服务生成的 UUID 文件，防止通过 ../ 读取其他磁盘文件。 */
    public byte[] read(String filename) {
        if (!validFilename(filename)) throw new ApiException(HttpStatus.NOT_FOUND, "没有找到该头像");
        try { return Files.readAllBytes(directory.resolve(filename)); }
        catch (IOException error) { throw new ApiException(HttpStatus.NOT_FOUND, "没有找到该头像"); }
    }

    /** 仅清理由本服务生成的图片；失败不影响已经提交的资料，由运维备份/清理目录处理。 */
    public void remove(String url) {
        if (url == null || !url.startsWith(URL_PREFIX)) return;
        String filename = url.substring(URL_PREFIX.length());
        if (!validFilename(filename)) return;
        try { Files.deleteIfExists(directory.resolve(filename)); }
        catch (IOException ignored) { /* 不把可清理的旧头像删除失败变成资料保存失败。 */ }
    }

    private boolean validFilename(String filename) {
        return filename.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg");
    }
    private ApiException invalidImage() {
        return new ApiException(HttpStatus.BAD_REQUEST, "头像格式无效，请重新选择 JPG、PNG 或 WebP 图片");
    }
}
