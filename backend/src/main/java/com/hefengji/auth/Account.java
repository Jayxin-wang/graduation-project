package com.hefengji.auth;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** 用户表。只保存 BCrypt 摘要，永远不保存或返回明文密码。 */
@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = "uk_users_phone", columnNames = "phone"),
        @UniqueConstraint(name = "uk_users_email", columnNames = "email")
})
public class Account {
    // 自增主键；对应 users.id，用于关联该用户的多条登录凭证。
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    // 手机号既是登录账号，也有数据库唯一约束；重复注册不能绕过数据库检查。
    @Column(nullable = false, length = 11)
    String phone;
    // 邮箱只有验证成功后才写入；未绑定为 NULL，多个用户可以同时未绑定。
    @Column(length = 254)
    String email;
    // BCrypt 带盐摘要，只能比对，不能把摘要“解密”为原密码。
    @Column(name = "password_hash", nullable = false, length = 100)
    String passwordHash;
    @Column(nullable = false, length = 40)
    String nickname;
    // 头像图片保存在后端 data/avatars；数据库只存 /api/avatars/... 地址。
    @Column(name = "avatar_url", length = 500)
    String avatarUrl;
    // 个人资料与账号保存在同一行；空生日表示未填写，性别默认保密。
    @Column(nullable = false, length = 10)
    String gender = "secret";
    LocalDate birthday;
    @Column(nullable = false, length = 50)
    String region = "";
    @Column(nullable = false, length = 80)
    String signature = "";
    // 为空表示尚未保存过新版资料，可导入一次旧浏览器资料，防止旧数据覆盖新修改。
    @Column(name = "profile_updated_at")
    Instant profileUpdatedAt;
    // 记录注册时同意的协议版本和创建时刻，便于后续追踪账号创建信息。
    @Column(name = "agreement_version", nullable = false, length = 20)
    String agreementVersion;
    @Column(name = "created_at", nullable = false)
    Instant createdAt;
    // 用户仍然保留 USER 身份；审核通过后 role 改为 FARMER，并额外获得农户接口权限。
    @Column(nullable = false, length = 20)
    String role = "USER";
    // 农户状态：NONE 未申请、PENDING 待审核、APPROVED 已认证、REJECTED 申请驳回、
    // REVOKED 管理员撤销身份、WITHDRAWN 本人主动放弃。后两者仍可重新申请。
    @Column(name = "farmer_status", nullable = false, length = 20)
    String farmerStatus = "NONE";
    @Column(name = "farmer_name", nullable = false, length = 80)
    String farmerName = "";
    @Column(name = "farmer_contact", nullable = false, length = 20)
    String farmerContact = "";
    @Column(name = "farmer_intro", nullable = false, length = 300)
    String farmerIntro = "";
    public String role() { return role; }
    public Long id() { return id; }
    public String phone() { return phone; }
    public String nickname() { return nickname; }
    public String farmerStatus() { return farmerStatus; }
    public void setFarmerStatus(String value) { farmerStatus = value; }
    public void setRole(String value) { role = value; }
    public void setFarmerProfile(String name, String contact, String intro) { farmerName = name; farmerContact = contact; farmerIntro = intro; }
    public String farmerName() { return farmerName; }
    public String farmerContact() { return farmerContact; }
    public String farmerIntro() { return farmerIntro; }
    // JPA 创建实体需要无参构造器；业务创建账号由 AuthService 填入字段。
    protected Account() {}
}
