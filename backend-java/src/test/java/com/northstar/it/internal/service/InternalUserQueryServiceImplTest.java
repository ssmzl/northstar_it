package com.northstar.it.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.when;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.PermissionService;
import com.northstar.it.internal.vo.InternalUserBriefVO;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class InternalUserQueryServiceImplTest {

    @Mock
    private PermissionService permissionService;

    @InjectMocks
    private InternalUserQueryServiceImpl service;

    @Test
    void briefReturnsMinimalFields() {
        LoginUser user = new LoginUser();
        user.setUserId(7L);
        user.setRealName("陈思远");
        user.setDepartmentId(3L);
        user.setDepartmentName("研发部");
        user.setRoleCodes(List.of("EMPLOYEE"));
        when(permissionService.getLoginUser(7L)).thenReturn(user);

        InternalUserBriefVO brief = service.brief(7L);

        assertThat(brief.userId()).isEqualTo(7L);
        assertThat(brief.name()).isEqualTo("陈思远");
        assertThat(brief.departmentId()).isEqualTo(3L);
        assertThat(brief.departmentName()).isEqualTo("研发部");
        assertThat(brief.roleCodes()).containsExactly("EMPLOYEE");
    }

    @Test
    void missingUserReturnsNotFound() {
        when(permissionService.getLoginUser(404L)).thenReturn(null);

        BizException ex = catchThrowableOfType(() -> service.brief(404L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
    }
}
