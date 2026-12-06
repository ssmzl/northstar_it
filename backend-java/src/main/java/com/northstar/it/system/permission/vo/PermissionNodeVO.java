package com.northstar.it.system.permission.vo;

import java.util.ArrayList;
import java.util.List;

/**
 * 权限树节点。
 */
public class PermissionNodeVO {

    private Long id;
    private Long parentId;
    private String code;
    private String name;
    private String type;
    private String module;
    private Integer sort;
    private List<PermissionNodeVO> children = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getParentId() {
        return parentId;
    }

    public void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getModule() {
        return module;
    }

    public void setModule(String module) {
        this.module = module;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public List<PermissionNodeVO> getChildren() {
        return children;
    }

    public void setChildren(List<PermissionNodeVO> children) {
        this.children = children;
    }
}
