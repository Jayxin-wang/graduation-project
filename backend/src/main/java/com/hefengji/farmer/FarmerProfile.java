package com.hefengji.farmer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Editable farmer storefront details, kept separate from the approved application audit record. */
@Entity
@Table(name = "farmer_profiles")
public class FarmerProfile {
    @Id
    @Column(name = "user_id", nullable = false)
    Long userId;

    @Column(name = "applicant_name", nullable = false, length = 80)
    String applicantName;
    @Column(name = "contact_phone", nullable = false, length = 20)
    String contactPhone;
    @Column(name = "village_town", nullable = false, length = 120)
    String villageTown;
    @Column(name = "base_name", nullable = false, length = 120)
    String baseName;
    @Column(name = "base_address", nullable = false, length = 200)
    String baseAddress;
    @Column(name = "product_types", nullable = false, length = 200)
    String productTypes;
    @Column(name = "base_intro", nullable = false, length = 500)
    String baseIntro;
    @Column(name = "application_note", nullable = false, length = 500)
    String applicationNote = "";
    @Column(name = "base_images", nullable = false, columnDefinition = "TEXT")
    String baseImages = "";
    @Column(name = "updated_at", nullable = false)
    Instant updatedAt;

    protected FarmerProfile() {}
}
