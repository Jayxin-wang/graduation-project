package com.hefengji.farmer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** 买家晒单和农户商品图片分目录保存；复用已有的真实图片解码、压缩及路径校验。 */
@Service
public class ReviewImageStorage {
    public static final String PREFIX = "/api/review-images/";
    private final ProductImageStorage delegate;
    public ReviewImageStorage(@Value("${app.review.image-directory:./data/review-images}") String directory) {
        delegate = new ProductImageStorage(directory);
    }
    public String store(Long ownerId, MultipartFile file) { return PREFIX + delegate.store(ownerId, file).substring(ProductImageStorage.URL_PREFIX.length()); }
    public boolean ownedImageExists(String url, Long ownerId) { return validUrl(url) && delegate.ownedImageExists(productUrl(url), ownerId); }
    public static boolean validUrl(String url) {
        return url != null && url.startsWith(PREFIX) && ProductImageStorage.isStoredUrl(productUrl(url));
    }
    public byte[] read(String filename) { return delegate.read(filename); }
    public void remove(String url) { if (validUrl(url)) delegate.remove(productUrl(url)); }
    private static String productUrl(String url) { return ProductImageStorage.URL_PREFIX + url.substring(PREFIX.length()); }
}