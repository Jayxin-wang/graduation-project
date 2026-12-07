package com.hefengji.farmer;

import com.hefengji.auth.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 公开商品图片的本地文件存储；与私有入驻证明材料隔离。
 *
 * 图片文件保存到 data/product-images，数据库只保存 /api/product-images/... 地址。
 * 服务端不使用客户端文件名，也不允许客户端传入磁盘路径，避免路径穿越和文件覆盖。
 */
@Service
public class ProductImageStorage {
    public static final String URL_PREFIX = "/api/product-images/";
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_EDGE = 2400;
    private static final long MAX_PIXELS = 24_000_000L;
    // 上传身份从登录态获取；用户与管理员使用不同前缀，防止账号编号重合造成图片归属混淆。
    private static final Pattern FILE_NAME = Pattern.compile("((?:[1-9][0-9]*|admin-[1-9][0-9]*))-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg");
    private static final Set<String> SUPPORTED_FORMATS = Set.of("jpeg", "jpg", "png");

    private final Path directory;

    public ProductImageStorage(@Value("${app.product.image-directory:./data/product-images}") String directory) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
    }

    /** 校验并压缩图片后保存，返回可直接写入商品记录的相对 URL。 */
    public String store(Long ownerId, MultipartFile file) {
        if (ownerId == null || ownerId < 1) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录");
        return storeForOwner(ownerId.toString(), file);
    }

    /** 管理员商品图片使用独立命名空间，不与普通账号或农户账号共用归属编号。 */
    public String storeAdmin(Long adminId, MultipartFile file) {
        if (adminId == null || adminId < 1) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录");
        return storeForOwner("admin-" + adminId, file);
    }

    private String storeForOwner(String ownerPrefix, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE_BYTES) {
            throw invalidImage("图片不能为空且不能超过 5MB");
        }

        byte[] sourceBytes;
        try {
            sourceBytes = file.getBytes();
        } catch (IOException error) {
            throw invalidImage("图片读取失败，请重新选择");
        }

        BufferedImage decoded = decode(sourceBytes);
        int width = decoded.getWidth();
        int height = decoded.getHeight();
        int outputWidth = width;
        int outputHeight = height;
        if (Math.max(width, height) > MAX_EDGE) {
            double scale = (double) MAX_EDGE / Math.max(width, height);
            outputWidth = Math.max(1, (int) Math.round(width * scale));
            outputHeight = Math.max(1, (int) Math.round(height * scale));
        }

        BufferedImage normalized = new BufferedImage(outputWidth, outputHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = normalized.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, outputWidth, outputHeight);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(decoded, 0, 0, outputWidth, outputHeight, null);
        } finally {
            graphics.dispose();
        }

        String filename = ownerPrefix + "-" + UUID.randomUUID() + ".jpg";
        Path target = directory.resolve(filename);
        try {
            Files.createDirectories(directory);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!ImageIO.write(normalized, "jpeg", output)) throw new IOException("JPEG writer unavailable");
            Files.write(target, output.toByteArray(), StandardOpenOption.CREATE_NEW);
            return URL_PREFIX + filename;
        } catch (IOException error) {
            remove(URL_PREFIX + filename);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "图片保存失败，请稍后重试");
        }
    }

    /** 只允许读取服务端生成的 UUID 文件名，防止 ../ 读取其他文件。 */
    public byte[] read(String filename) {
        if (!validFilename(filename)) throw new ApiException(HttpStatus.NOT_FOUND, "没有找到该图片");
        try {
            return Files.readAllBytes(directory.resolve(filename));
        } catch (IOException error) {
            throw new ApiException(HttpStatus.NOT_FOUND, "没有找到该图片");
        }
    }

    /** 用于商品提交时识别商品上传接口生成的图片地址。 */
    public static boolean isStoredUrl(String value) {
        return value != null && value.startsWith(URL_PREFIX)
                && validFilename(value.substring(URL_PREFIX.length()));
    }

    /** 提交商品时不能引用其他用户上传的文件，也不能引用已丢失的本地文件。 */
    public boolean ownedImageExists(String url, Long userId) {
        return belongsTo(url, userId) && Files.isRegularFile(directory.resolve(url.substring(URL_PREFIX.length())));
    }

    /** 管理员之间共用管理端图片空间；仍要求 URL 为服务端生成且文件真实存在。 */
    public boolean adminImageExists(String url, Long adminId) {
        return adminId != null && isStoredUrl(url) && url.startsWith(URL_PREFIX + "admin-" + adminId + "-")
                && Files.isRegularFile(directory.resolve(url.substring(URL_PREFIX.length())));
    }

    /** 编辑时可保留已经存在的历史图片，不允许提交指向缺失文件的地址。 */
    public boolean imageExists(String url) {
        return isStoredUrl(url) && Files.isRegularFile(directory.resolve(url.substring(URL_PREFIX.length())));
    }

    private static boolean belongsTo(String url, Long userId) {
        return userId != null && isStoredUrl(url) && url.startsWith(URL_PREFIX + userId + "-");
    }

    private BufferedImage decode(byte[] bytes) {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) throw invalidImage("图片格式无法识别，请选择 JPG 或 PNG 图片");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage("图片格式无法识别，请选择 JPG 或 PNG 图片");
            var reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (!SUPPORTED_FORMATS.contains(format) || width < 1 || height < 1
                        || (long) width * height > MAX_PIXELS) {
                    throw invalidImage("图片格式或尺寸不符合要求，请选择 JPG 或 PNG 图片");
                }
                BufferedImage image = reader.read(0);
                if (image == null) throw invalidImage("图片无法读取，请重新选择");
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException error) {
            throw invalidImage("图片读取失败，请重新选择");
        }
    }

    public void remove(String url) {
        if (!isStoredUrl(url)) return;
        try {
            Files.deleteIfExists(directory.resolve(url.substring(URL_PREFIX.length())));
        } catch (IOException ignored) {
            // 清理失败不影响已经提交的商品，后续可由运维统一清理目录。
        }
    }

    private static boolean validFilename(String filename) {
        return filename != null && FILE_NAME.matcher(filename).matches();
    }

    private static ApiException invalidImage(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
