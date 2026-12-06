package com.northstar.it.system.department.vo;

import java.util.ArrayList;
import java.util.List;

/**
 * 部门树节点。
 */
public class DepartmentNodeVO {

    private Long id;
    private Long parentId;
    private String name;
    private String code;
    private Integer depth;
    private Integer sort;
    private Long leaderUserId;
    private String leaderName;
    private Integer status;
    private List<DepartmentNodeVO> children = new ArrayList<>();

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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Integer getDepth() {
        return depth;
    }

    public void setDepth(Integer depth) {
        this.depth = depth;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Long getLeaderUserId() {
        return leaderUserId;
    }

    public void setLeaderUserId(Long leaderUserId) {
        this.leaderUserId = leaderUserId;
    }

    public String getLeaderName() {
        return leaderName;
    }

    public void setLeaderName(String leaderName) {
        this.leaderName = leaderName;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public List<DepartmentNodeVO> getChildren() {
        return children;
    }

    public void setChildren(List<DepartmentNodeVO> children) {
        this.children = children;
    }
}
