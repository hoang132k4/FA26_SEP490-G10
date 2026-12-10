package com.jeps.modules.admin.dto;

import com.jeps.common.constants.RoleEnum;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UserUpdateRequest {

    @NotNull(message = "Vui lòng chọn vai trò.")
    private RoleEnum role;

    @NotBlank(message = "Vui lòng chọn trạng thái tài khoản.")
    private String accountStatus;
}
