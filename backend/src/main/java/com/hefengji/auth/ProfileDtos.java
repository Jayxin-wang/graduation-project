package com.hefengji.auth;

import jakarta.validation.constraints.*;
import java.time.LocalDate;

/** 资料编辑白名单：客户端不能通过此接口修改手机号、密码、账号编号或管理员权限。 */
public final class ProfileDtos {
    private ProfileDtos() {}

    /**
     * expectedUserId 仅用于核对“打开弹窗的账号”和当前 Cookie 是否一致，不是更新目标。
     * importLegacy=true 只在数据库从未保存新版资料时生效，用于保留旧浏览器的编辑内容。
     * avatarUrl 接受当前头像地址、空字符串或前端压缩后的图片 Data URL。
     */
    public record UpdateRequest(
            @NotNull @Positive Long expectedUserId,
            @NotBlank(message = "请填写昵称") @Size(max = 40, message = "昵称过长") String nickname,
            @Size(max = 400000, message = "头像过大，请重新选择图片") String avatarUrl,
            @NotNull @Pattern(regexp = "male|female|secret", message = "请选择有效的性别") String gender,
            @PastOrPresent(message = "生日不能晚于今天") LocalDate birthday,
            @NotNull @Size(max = 50, message = "地区最多填写 50 个字") String region,
            @NotNull @Size(max = 80, message = "个性签名最多填写 80 个字") String signature,
            boolean importLegacy) {}
}
