package com.northstar.it.system.config.service;

import com.northstar.it.system.config.dto.ConfigUpdateRequest;
import com.northstar.it.system.config.vo.ConfigVO;
import java.util.List;

public interface ConfigService {

    List<ConfigVO> list();

    void update(ConfigUpdateRequest request);

    String getString(String key, String defaultValue);

    int getInt(String key, int defaultValue);

    boolean getBoolean(String key, boolean defaultValue);
}
