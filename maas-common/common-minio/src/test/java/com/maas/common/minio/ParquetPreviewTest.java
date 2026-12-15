/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.hadoop.example.GroupWriteSupport;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.MessageTypeParser;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.Types;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parquet 预览回归：基础 schema、行数限制与嵌套 LIST。 */
class ParquetPreviewTest {

    @TempDir
    java.nio.file.Path tempDir;

    @Test
    void readsSchemaRowsAndLimit() throws Exception {
        File file = writeSample(tempDir.resolve("sample.parquet").toFile());
        ParquetPreview.Preview preview = ParquetPreview.read(file, 1);

        assertEquals(2, preview.rowCount());
        assertEquals(2, preview.columns().size());
        assertEquals("name", preview.columns().get(0).name());
        assertEquals(1, preview.rows().size());
        assertEquals("alice", preview.rows().get(0).get(0));
    }

    @Test
    void readsNestedListSchema() throws Exception {
        MessageType schema = MessageTypeParser.parseMessageType(
                "message robot {"
                        + " required int64 label;"
                        + " optional group inputs (LIST) {"
                        + "   repeated group list {"
                        + "     optional double item;"
                        + "   }"
                        + " }"
                        + "}");
        Configuration conf = new Configuration(false);
        GroupWriteSupport.setSchema(schema, conf);
        File file = tempDir.resolve("nested.parquet").toFile();
        SimpleGroupFactory factory = new SimpleGroupFactory(schema);
        Group row = factory.newGroup().append("label", 7L);
        Group inputs = row.addGroup("inputs");
        inputs.addGroup("list").append("item", 0.5d);
        inputs.addGroup("list").append("item", -0.25d);
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new Path(file.toURI()))
                .withConf(conf)
                .withType(schema)
                .build()) {
            writer.write(row);
        }

        ParquetPreview.Preview preview = ParquetPreview.read(file, 10);

        assertEquals(1, preview.rowCount());
        assertEquals("LIST", preview.columns().get(1).type());
        assertEquals("7", preview.rows().get(0).get(0));
        assertTrue(preview.rows().get(0).get(1).contains("item=0.5"));
    }

    private static File writeSample(File file) throws Exception {
        MessageType schema = Types.buildMessage()
                .required(PrimitiveType.PrimitiveTypeName.BINARY).named("name")
                .required(PrimitiveType.PrimitiveTypeName.INT32).named("age")
                .named("person");
        Configuration conf = new Configuration(false);
        conf.set("fs.defaultFS", "file:///");
        conf.set("fs.file.impl", "org.apache.hadoop.fs.RawLocalFileSystem");
        try (ParquetWriter<Group> writer = ExampleParquetWriter
                .builder(new Path(file.toURI()))
                .withType(schema)
                .withConf(conf)
                .build()) {
            SimpleGroupFactory factory = new SimpleGroupFactory(schema);
            writer.write(factory.newGroup().append("name", "alice").append("age", 30));
            writer.write(factory.newGroup().append("name", "bob").append("age", 40));
        }
        return file;
    }
}
