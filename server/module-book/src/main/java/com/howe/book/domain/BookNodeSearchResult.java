package com.howe.book.domain;

import java.util.List;

/** 节点搜索摘要，路径按根分类到当前节点排序。 */
public record BookNodeSearchResult(String id, String nodeType, String title, List<String> path) {}
