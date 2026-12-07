package com.northstar.it.knowledge.vo;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识分类树节点。
 */
public class KnowledgeCategoryNodeVO {

    private Long id;
    private Long parentId;
    private String name;
    private String code;
    private Integer sort;
    private Integer status;
    private List<KnowledgeCategoryNodeVO> children = new ArrayList<>();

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

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public List<KnowledgeCategoryNodeVO> getChildren() {
        return children;
    }

    public void setChildren(List<KnowledgeCategoryNodeVO> children) {
        this.children = children;
    }
}
