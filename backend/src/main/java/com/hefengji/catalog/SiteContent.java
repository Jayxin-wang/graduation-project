package com.hefengji.catalog;
import jakarta.persistence.*;
import java.time.Instant;

/** 单例页面配置，固定 id=1；正文按普通文本渲染，不接受 HTML 脚本。 */
@Entity @Table(name = "site_content")
public class SiteContent {
    @Id Integer id;
    @Column(nullable = false, length = 120) String announcement;
    @Column(name = "hero_title", nullable = false, length = 80) String heroTitle;
    @Column(name = "hero_subtitle", nullable = false, length = 200) String heroSubtitle;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    protected SiteContent() {}
}

