-- 在已有 devices 和四张 benchmark_* 原始表的 MySQL 8 库执行。可重复运行，只重建自动派生结果。
-- 使用独立连接执行整个文件，遇到错误应立即退出并回滚，不要使用 mysql --force。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS benchmark_links (
    series_id INT UNSIGNED PRIMARY KEY,
    device_id BIGINT NULL,
    target_category VARCHAR(32) NOT NULL,
    match_status ENUM('matched','variant','review','unmatched') NOT NULL,
    reason VARCHAR(80) NOT NULL,
    device_version BIGINT NULL,
    FOREIGN KEY (series_id) REFERENCES benchmark_series(series_id) ON DELETE CASCADE,
    FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE,
    KEY idx_target (device_id,match_status),
    CHECK ((match_status IN ('matched','variant')) = (device_id IS NOT NULL))
) ENGINE=InnoDB COMMENT='按测试对象关联档案，variant 仅供查阅具体配置';

CREATE TABLE IF NOT EXISTS benchmark_chip_refs (
    device_id BIGINT PRIMARY KEY,
    chip_id BIGINT NOT NULL,
    device_version BIGINT NOT NULL,
    chip_version BIGINT NOT NULL,
    FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE,
    FOREIGN KEY (chip_id) REFERENCES devices(id) ON DELETE CASCADE,
    CHECK (device_id <> chip_id)
) ENGINE=InnoDB COMMENT='整机唯一明确的处理器或移动显卡，仅用于芯片参考成绩';

CREATE TABLE IF NOT EXISTS benchmark_quality_flags (
    series_id INT UNSIGNED NOT NULL,
    flag VARCHAR(48) NOT NULL,
    detail VARCHAR(255) NOT NULL,
    blocks_comparison BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (series_id,flag),
    KEY idx_flag (flag),
    FOREIGN KEY (series_id) REFERENCES benchmark_series(series_id) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='自动检测的质量标记，保留原始分数和坐标';

START TRANSACTION WITH CONSISTENT SNAPSHOT;

-- 只统一空格、大小写和已核实的同名写法。保留 +、Pro、Ultra、领先版和所有配置后缀。
CREATE TEMPORARY TABLE bm_models (
    id BIGINT PRIMARY KEY, category VARCHAR(32), brand VARCHAR(64), model VARCHAR(240),
    version_no BIGINT, spec VARCHAR(512), KEY idx_model(category,brand,model)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;

INSERT INTO bm_models
SELECT id, category, LOWER(brand),
       LOWER(REGEXP_REPLACE(IF(LEFT(name,CHAR_LENGTH(brand))=brand,
           SUBSTRING(name,CHAR_LENGTH(brand)+1),name),'[[:space:]]+','')),
       edit_version,
       LOWER(REGEXP_REPLACE(CASE WHEN category='laptops' THEN specs->>'$."显卡"'
             WHEN category IN ('phones','tablets') THEN specs->>'$."处理器"' END,'[[:space:]]+',''))
FROM devices WHERE deleted=0 AND category IN ('phones','tablets','laptops','mobile-socs','gpus');

-- 同一套键也用于整机规格。笔记本显卡必须明确为 Laptop GPU 或 AMD 移动版本。
UPDATE bm_models SET model=CASE
    WHEN category='mobile-socs' AND brand='apple' THEN REPLACE(model,'仿生','bionic')
    WHEN category='mobile-socs' AND brand='高通' THEN REPLACE(model,'8至尊版','8elite')
    WHEN category='gpus' AND brand='nvidia' AND model LIKE '%laptopgpu'
        THEN REPLACE(REPLACE(model,'geforce',''),'laptopgpu','')
    WHEN category='gpus' AND brand='amd' AND model REGEXP '^radeonrx[0-9]+[ms](xt)?$'
        THEN REPLACE(model,'radeon','')
    WHEN category='gpus' THEN NULL
    ELSE model END;
CREATE TEMPORARY TABLE bm_chips LIKE bm_models;
INSERT INTO bm_chips SELECT * FROM bm_models WHERE category IN ('mobile-socs','gpus') AND model IS NOT NULL;

CREATE TEMPORARY TABLE bm_sources (
    id INT UNSIGNED PRIMARY KEY, category VARCHAR(32), brand VARCHAR(64), model VARCHAR(240),
    variant BOOLEAN DEFAULT FALSE, soc VARCHAR(128), KEY idx_model(category,brand,model)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;

INSERT INTO bm_sources(id,category,brand,model,soc)
SELECT series_id,CASE WHEN chart_slug IN ('battery-life-5-0','charge-curves') THEN 'phones'
                      WHEN chart_slug='laptop-gpu-efficiency' THEN 'gpus'
                      ELSE 'mobile-socs' END,
       CASE WHEN brand_group='苹果' THEN 'apple' WHEN brand_group='红米' THEN 'redmi'
            WHEN brand_group='谷歌' OR (brand_group='其他' AND model_name LIKE 'Google Pixel%') THEN 'google'
            WHEN brand_group='Realme' THEN '真我'
            WHEN chart_slug='laptop-gpu-efficiency' THEN LOWER(SUBSTRING_INDEX(brand_group,' ',1))
            ELSE LOWER(brand_group) END,
       LOWER(REGEXP_REPLACE(model_name,'[[:space:]]+','')),
       LOWER(REGEXP_REPLACE(metadata->>'$.soc','[[:space:]]+',''))
FROM benchmark_series;

UPDATE bm_sources SET model=CASE
    WHEN brand='redmi' THEN REGEXP_REPLACE(model,'^红米','')
    WHEN LEFT(model,CHAR_LENGTH(brand))=brand THEN SUBSTRING(model,CHAR_LENGTH(brand)+1)
    ELSE model END WHERE category='phones';
UPDATE bm_sources SET model=CASE
    WHEN brand IN ('redmi','一加') THEN REPLACE(model,'至尊版','ultra')
    WHEN brand='三星' AND model REGEXP '^s[0-9]' THEN CONCAT('galaxy',model)
    ELSE model END WHERE category='phones';
UPDATE bm_sources SET model=CONCAT(model,'bionic')
WHERE category='mobile-socs' AND brand='apple' AND model IN ('a14','a15','a16');

-- 这些型号可以归到同一个芯片档案下，但不可把子版本当作通用成绩。
UPDATE bm_sources SET variant=TRUE, model=CASE
    WHEN model LIKE '玄戒o3(%' THEN '玄戒o3'
    WHEN model LIKE 'a15(%' THEN 'a15bionic'
    WHEN model='a14(ipad)' THEN 'a14bionic'
    WHEN model='8gen2领先版(红魔)' THEN '骁龙8gen2(领先版)'
    WHEN model='rtx4070new' THEN 'rtx4070' END
WHERE (brand='小米' AND model IN ('玄戒o3(lpd5x)','玄戒o3(lpd6)'))
   OR (brand='apple' AND model IN ('a15(4gpu)','a15(5gpu)','a15(iphone13)','a15(iphone13pm)','a14(ipad)'))
   OR (brand='高通' AND model='8gen2领先版(红魔)')
   OR (brand='nvidia' AND model='rtx4070new');

-- 续航榜只使用站点明确给出的充电关联，并用充电记录的 SoC 复核同名手机。
CREATE TEMPORARY TABLE bm_charge AS
SELECT s.brand,s.model,b.series_id,b.metadata
FROM bm_sources s JOIN benchmark_series b ON b.series_id=s.id WHERE b.chart_slug='charge-curves';
CREATE TEMPORARY TABLE bm_tests AS
SELECT s.id, s.category, s.brand, s.model, s.variant,
       COALESCE(s.soc,LOWER(REGEXP_REPLACE(ch.metadata->>'$.soc','[[:space:]]+',''))) AS soc,
       CASE WHEN b.metadata->>'$.chargeSeriesId' IS NOT NULL AND
           (ch.series_id IS NULL OR s.brand<>ch.brand OR s.model<>ch.model) THEN 1 ELSE 0 END AS broken
FROM bm_sources s JOIN benchmark_series b ON b.series_id=s.id
LEFT JOIN bm_charge ch ON ch.series_id=CAST(b.metadata->>'$.chargeSeriesId' AS UNSIGNED);

CREATE TEMPORARY TABLE bm_candidates AS
SELECT t.id,t.category,t.variant,t.model,t.soc,t.broken,
       COUNT(d.id) AS hits,MIN(d.id) AS target,MIN(d.version_no) AS version_no,MIN(d.spec) AS spec
FROM bm_tests t LEFT JOIN bm_models d ON d.category=t.category AND d.brand=t.brand AND d.model=t.model
GROUP BY t.id,t.category,t.variant,t.model,t.soc,t.broken;

-- 不采用子串匹配。例如 8 Elite 和 8 Elite Gen5、9030 和 9030 Pro 均不能互换。
CREATE TEMPORARY TABLE bm_results AS
SELECT *,CASE
    WHEN broken=1 THEN 'invalid_charge_link'
    WHEN hits>1 THEN 'ambiguous'
    WHEN hits=0 AND (model LIKE '%(%' OR model REGEXP '(ultra|-max|xl)$') THEN 'check_variant'
    WHEN hits=0 THEN 'no_catalog_model'
    WHEN soc IS NOT NULL AND (spec IS NULL OR
       REGEXP_REPLACE(spec,'^(高通|联发科|华为|apple|google|小米|三星)','') <> soc)
        THEN 'check_soc'
    WHEN variant THEN 'specific_variant'
    ELSE 'brand_and_model' END AS reason
FROM bm_candidates;

-- 只刷新本脚本维护的三张派生表，原表及用户数据均不写入。
DELETE FROM benchmark_links;
INSERT INTO benchmark_links
SELECT id, IF(reason IN ('brand_and_model','specific_variant'),target,NULL), category,
       CASE reason WHEN 'brand_and_model' THEN 'matched' WHEN 'specific_variant' THEN 'variant'
            WHEN 'no_catalog_model' THEN 'unmatched' ELSE 'review' END,
       reason, IF(reason IN ('brand_and_model','specific_variant'),version_no,NULL)
FROM bm_results;

DELETE FROM benchmark_chip_refs;
INSERT INTO benchmark_chip_refs
SELECT d.id,MIN(c.id),d.version_no,MIN(c.version_no)
FROM bm_models d JOIN bm_chips c
  ON c.category=IF(d.category='laptops','gpus','mobile-socs')
 AND CONCAT(c.brand,c.model)=CASE
       WHEN d.category='laptops' THEN REGEXP_REPLACE(REPLACE(REPLACE(REPLACE(
             d.spec,'geforce',''),'radeon',''),'laptopgpu',''),'[(][0-9]+w[)]$','')
       WHEN d.spec LIKE '高通骁龙%' THEN REGEXP_REPLACE(REPLACE(d.spec,'8至尊版','8elite'),'5g$','')
       WHEN d.spec LIKE 'apple%' THEN REPLACE(d.spec,'仿生','bionic')
       ELSE d.spec END
WHERE d.category IN ('phones','tablets','laptops')
GROUP BY d.id,d.version_no HAVING COUNT(*)=1;

DELETE FROM benchmark_quality_flags;
INSERT INTO benchmark_quality_flags
SELECT series_id,UPPER(curve_method),
       CASE curve_method WHEN 'fitted_svg' THEN '拟合线采样，仅可在覆盖范围内估算'
            WHEN 'scatter_svg' THEN '离散实测点，禁止连线和插值'
            ELSE '折线采样，仅可在覆盖范围内估算' END, FALSE
FROM benchmark_series WHERE curve_method IS NOT NULL;

INSERT INTO benchmark_quality_flags
SELECT series_id,'VARIANT_ONLY','具体配置成绩，仅限查看该型号的原始记录',TRUE
FROM benchmark_links WHERE match_status='variant';

-- 只按同一品牌、同一具体配置和原站权重复算，分项和总分各保留一位小数，容许 0.1 的舍入误差。
CREATE TEMPORARY TABLE bm_scores AS
SELECT brand_group,
       CASE LOWER(REGEXP_REPLACE(model_name,'[[:space:]]+',''))
            WHEN 'a15(iphone13pm)' THEN 'a15(5gpu)'
            WHEN 'a15(iphone13)' THEN 'a15(4gpu)'
            ELSE LOWER(REGEXP_REPLACE(model_name,'[[:space:]]+','')) END AS model,
       chart_slug,s.series_id,r.score
FROM benchmark_series s JOIN benchmark_rankings r ON r.series_id=s.series_id AND r.metric='score'
WHERE chart_slug IN ('chip-overall','chip-cpu','chip-gpu');

CREATE TEMPORARY TABLE bm_weights AS
SELECT brand_group,model,MAX(IF(chart_slug='chip-overall',score,NULL)) AS overall,
       MAX(IF(chart_slug='chip-cpu',score,NULL)) AS cpu,
       MAX(IF(chart_slug='chip-gpu',score,NULL)) AS gpu,
       COUNT(*) AS n
FROM bm_scores GROUP BY brand_group,model;

INSERT INTO benchmark_quality_flags
SELECT s.series_id,'WEIGHT_MISMATCH',
       CONCAT('原站综合分 ',ROUND(w.overall,1),'，CPU × 70% + GPU × 30% = ',ROUND(w.cpu*0.7+w.gpu*0.3,2)),TRUE
FROM bm_scores s JOIN bm_weights w USING(brand_group,model)
WHERE w.n=3 AND ABS(w.overall-w.cpu*0.7-w.gpu*0.3)>0.1;

INSERT INTO benchmark_quality_flags
SELECT s.series_id,'WEIGHT_UNVERIFIED','无法确认对应的 CPU、GPU 版本，综合分未复核',TRUE
FROM bm_scores s JOIN bm_weights w USING(brand_group,model)
WHERE s.chart_slug='chip-overall' AND (w.n<>3 OR w.cpu IS NULL OR w.gpu IS NULL);

INSERT INTO benchmark_quality_flags
SELECT s.series_id,'MISSING_1440P','缺少 1440P 成绩，仅保留实际收录的分辨率',FALSE
FROM benchmark_series s WHERE s.chart_slug='gfxbench-5'
AND NOT EXISTS (SELECT 1 FROM benchmark_rankings r WHERE r.series_id=s.series_id AND r.metric='1440p');

-- 同序号相邻点检测。充电累计能量应单调，显卡分数允许随功耗升高出现波动。
CREATE TEMPORARY TABLE bm_deltas AS
SELECT p.series_id,s.chart_slug,
       p.x_value-LAG(p.x_value) OVER w AS dx, p.y_value-LAG(p.y_value) OVER w AS dy
FROM benchmark_curve_points p JOIN benchmark_series s ON s.series_id=p.series_id
WINDOW w AS (PARTITION BY p.series_id ORDER BY p.point_no);

INSERT INTO benchmark_quality_flags
SELECT DISTINCT series_id,'DUPLICATE_POINT','重复采样点，计算前去重',FALSE
FROM bm_deltas WHERE dx=0 AND dy=0;
INSERT INTO benchmark_quality_flags
SELECT DISTINCT series_id,'ENERGY_DIP','累计输入能量回落不超过 0.001 Wh，计算时取前序最大值',FALSE
FROM bm_deltas WHERE chart_slug='charge-curves' AND dy BETWEEN -0.001 AND -0.000001;
INSERT INTO benchmark_quality_flags
SELECT DISTINCT series_id,'INVALID_CURVE','横轴逆序、同一横坐标取值冲突或充电能量异常回落',TRUE
FROM bm_deltas WHERE dx<0 OR (dx=0 AND dy<>0) OR (chart_slug='charge-curves' AND dy< -0.001);
INSERT INTO benchmark_quality_flags
SELECT DISTINCT series_id,'SCORE_DIP','分数有波动，保留原始趋势',FALSE
FROM bm_deltas WHERE chart_slug<>'charge-curves' AND dy<0;

DROP TEMPORARY TABLE bm_deltas,bm_weights,bm_scores,bm_results,bm_candidates,bm_tests,bm_charge,bm_sources,bm_chips,bm_models;
COMMIT;
