/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.ParquetReader;
import org.apache.parquet.hadoop.example.GroupReadSupport;
import org.apache.parquet.hadoop.metadata.BlockMetaData;
import org.apache.parquet.hadoop.metadata.ParquetMetadata;
import org.apache.parquet.schema.GroupType;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.Type;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Parquet 只读预览：读取 schema 与有限行（列式数据文件）。
 *
 * <p>分层：common-minio。基于 parquet-hadoop 读取本地临时文件；仅预览少量行，不做全量加载。</p>
 */
public final class ParquetPreview {

    /** 单元格最大展示长度，避免嵌套结构撑爆接口响应。 */
    private static final int MAX_CELL_CHARS = 2000;

    /** 最大递归深度，防止异常 schema 导致无限展开。 */
    private static final int MAX_DEPTH = 6;

    private ParquetPreview() {
    }

    /** 列。 */
    public record Column(String name, String type) {
    }

    /** 预览结果。 */
    public record Preview(List<Column> columns, long rowCount, List<List<String>> rows) {
    }

    private static Configuration conf() {
        Configuration conf = new Configuration(false);
        conf.set("fs.defaultFS", "file:///");
        conf.set("fs.file.impl", "org.apache.hadoop.fs.RawLocalFileSystem");
        return conf;
    }

    /** 读取 Parquet 文件预览（最多 maxRows 行）。 */
    public static Preview read(File file, int maxRows) throws Exception {
        Configuration conf = conf();
        Path path = new Path(file.toURI());
        ParquetMetadata md = ParquetFileReader.readFooter(conf, path,
                org.apache.parquet.format.converter.ParquetMetadataConverter.NO_FILTER);
        MessageType schema = md.getFileMetaData().getSchema();
        long rowCount = 0;
        for (BlockMetaData block : md.getBlocks()) {
            rowCount += block.getRowCount();
        }
        List<Column> columns = new ArrayList<>();
        for (Type field : schema.getFields()) {
            columns.add(new Column(field.getName(), typeName(field)));
        }
        List<List<String>> rows = new ArrayList<>();
        try (ParquetReader<Group> reader = ParquetReader
                .builder(new GroupReadSupport(), path).withConf(conf).build()) {
            Group group;
            while (rows.size() < maxRows && (group = reader.read()) != null) {
                List<String> row = new ArrayList<>(columns.size());
                for (int i = 0; i < columns.size(); i++) {
                    row.add(format(group, i, schema.getType(i), 0));
                }
                rows.add(row);
            }
        }
        return new Preview(columns, rowCount, rows);
    }

    /** 字段类型：优先 primitive 名，其次逻辑类型，最后 GROUP。 */
    private static String typeName(Type field) {
        if (field.isPrimitive()) {
            PrimitiveType.PrimitiveTypeName primitive = field.asPrimitiveType().getPrimitiveTypeName();
            return primitive.name();
        }
        if (field.getOriginalType() != null) {
            return field.getOriginalType().name();
        }
        if (field.getLogicalTypeAnnotation() != null) {
            return field.getLogicalTypeAnnotation().toString();
        }
        return "GROUP";
    }

    /** 读取字段值；嵌套 group/list/map 递归展开为可读文本。 */
    private static String format(Group group, int fieldIndex, Type field, int depth) {
        int count = group.getFieldRepetitionCount(fieldIndex);
        if (count == 0) {
            return "";
        }
        if (field.isPrimitive()) {
            if (count == 1) {
                return truncate(valueText(group, fieldIndex, 0));
            }
            List<String> values = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                values.add(valueText(group, fieldIndex, i));
            }
            return truncate("[" + String.join(", ", values) + "]");
        }
        if (depth >= MAX_DEPTH) {
            return "<...>";
        }
        List<String> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            values.add(formatGroup(group.getGroup(fieldIndex, i), field.asGroupType(), depth + 1));
        }
        return truncate(count == 1 ? values.get(0) : "[" + String.join(", ", values) + "]");
    }

    /** 递归格式化 group（对象/列表元素）。 */
    private static String formatGroup(Group group, GroupType schema, int depth) {
        StringBuilder out = new StringBuilder("{");
        List<Type> fields = schema.getFields();
        for (int i = 0; i < fields.size(); i++) {
            String value = format(group, i, fields.get(i), depth);
            if (value.isEmpty()) {
                continue;
            }
            if (out.length() > 1) {
                out.append(", ");
            }
            out.append(fields.get(i).getName()).append('=').append(value);
        }
        return out.append('}').toString();
    }

    /** primitive 值文本；异常时回退占位，避免单行坏数据中断整表预览。 */
    private static String valueText(Group group, int fieldIndex, int valueIndex) {
        try {
            return group.getValueToString(fieldIndex, valueIndex);
        } catch (RuntimeException ex) {
            return "<unreadable>";
        }
    }

    /** 截断超长单元格。 */
    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= MAX_CELL_CHARS ? value : value.substring(0, MAX_CELL_CHARS) + "…";
    }
}
