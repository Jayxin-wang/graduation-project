package com.hefengji.farmer;

import jakarta.persistence.*;
import java.time.Instant;

/** Farmer application record: applicant, farm details, image URLs, and review result. */
@Entity
@Table(name = "farmer_applications")
public class FarmerApplication {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "user_id", nullable = false)
    Long userId;

    // farmerName and intro are legacy columns retained for backward compatibility.
    @Column(name = "farmer_name", nullable = false, length = 80)
    String farmerName;
    @Column(name = "contact_phone", nullable = false, length = 20)
    String contactPhone;
    // intro is the legacy summary; baseIntro stores the new farm introduction.
    @Column(nullable = false, length = 300)
    String intro;
    @Column(name = "base_intro", nullable = false, length = 500)
    String baseIntro;

    @Column(name = "applicant_name", nullable = false, length = 80)
    String applicantName;
    @Column(name = "village_town", nullable = false, length = 120)
    String villageTown;
    @Column(name = "base_name", nullable = false, length = 120)
    String baseName;
    @Column(name = "base_address", nullable = false, length = 200)
    String baseAddress;
    @Column(name = "product_types", nullable = false, length = 200)
    String productTypes;
    @Column(name = "identity_image", nullable = false, length = 1000)
    String identityImage = "";
    @Column(name = "base_image", nullable = false, length = 1000)
    String baseImage;
    // 新版申请允许每类材料上传多张图片；旧的单图字段保留，兼容历史数据和旧接口。
    @Column(name = "identity_images", nullable = false, columnDefinition = "TEXT")
    String identityImages = "";
    @Column(name = "base_images", nullable = false, columnDefinition = "TEXT")
    String baseImages = "";
    @Column(name = "operation_images", nullable = false, columnDefinition = "TEXT")
    String operationImages = "";
    @Column(name = "application_note", nullable = false, length = 500)
    String applicationNote;

    @Column(nullable = false, length = 20)
    String status;
    @Column(name = "review_note", nullable = false, length = 300)
    String reviewNote = "";
    @Column(name = "created_at", nullable = false)
    Instant createdAt;
    @Column(name = "reviewed_at")
    Instant reviewedAt;
    @Column(name = "reviewed_by")
    Long reviewedBy;
    protected FarmerApplication() {}
}
