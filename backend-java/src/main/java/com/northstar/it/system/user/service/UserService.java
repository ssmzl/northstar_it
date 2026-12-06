package com.northstar.it.system.user.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.system.user.dto.UserCreateRequest;
import com.northstar.it.system.user.dto.UserQuery;
import com.northstar.it.system.user.dto.UserUpdateRequest;
import com.northstar.it.system.user.vo.PasswordResetVO;
import com.northstar.it.system.user.vo.UserVO;
import java.util.List;

public interface UserService {

    PageResult<UserVO> page(UserQuery query);

    UserVO create(UserCreateRequest request);

    UserVO detail(Long id);

    void update(Long id, UserUpdateRequest request);

    void updateStatus(Long id, Integer status);

    void updateRoles(Long id, List<Long> roleIds);

    PasswordResetVO resetPassword(Long id);

    void delete(Long id);
}
