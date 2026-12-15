-- syft 生成的构件字段可能超长：加宽 image_component / image_feature
ALTER TABLE image_component ALTER COLUMN name    TYPE VARCHAR(512);
ALTER TABLE image_component ALTER COLUMN version TYPE VARCHAR(256);
ALTER TABLE image_component ALTER COLUMN type    TYPE VARCHAR(128);
ALTER TABLE image_component ALTER COLUMN license TYPE TEXT;
ALTER TABLE image_component ALTER COLUMN purl    TYPE TEXT;
ALTER TABLE image_component ALTER COLUMN source  TYPE VARCHAR(64);
ALTER TABLE image_component ALTER COLUMN ecosystem TYPE VARCHAR(64);
ALTER TABLE image_component ALTER COLUMN category  TYPE VARCHAR(64);

ALTER TABLE image_feature ALTER COLUMN value  TYPE VARCHAR(256);
ALTER TABLE image_feature ALTER COLUMN source TYPE VARCHAR(64);
COMMENT ON COLUMN image_component.purl IS '包标识（syft 可能含 qualifiers，较长）';
