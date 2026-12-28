-- MySQL 8。备份、停写并选中已安装纠错和详细规格表的目标库，遇错回滚。
-- 只更新已知旧值，不覆盖已审核的电池纠错。来源和版本见 docs/手机电池容量核对.md。
SET NAMES utf8mb4;
START TRANSACTION;

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '5000mAh')
WHERE slug = 'google-pixel-7-pro' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '5003mAh / 30W有线+23W无线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4821mAh')
WHERE slug = 'google-pixel-fold' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '5003mAh / 30W有线+23W无线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4575mAh')
WHERE slug = 'google-pixel-8' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4700mAh / 30W有线+21W无线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '5060mAh')
WHERE slug = 'google-pixel-9-pro-xl' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4700mAh / 45W有线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4300mAh（国行，65W） / 4310mAh（埃及版，50W）'),
    summary = IF(BINARY summary = BINARY '2021年OPPO主流机型，搭载高通 骁龙 720G与6.4 英寸，配备4310mAh电池。',
                 'OPPO Reno 6 国行版配备4300mAh电池，埃及版为4310mAh。', summary)
WHERE slug = 'oppo-reno-6' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4310mAh / 65W有线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '6200mAh（国行） / 6500mAh（国际版） / 80W有线'),
    summary = IF(BINARY summary = BINARY '2026年OPPO主流机型，搭载高通 骁龙 7 Gen 4与6.59 英寸，配备6500mAh电池。',
                 'OPPO Reno 15 国行版配备6200mAh电池，国际版为6500mAh。', summary)
WHERE slug = 'oppo-reno-15' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '6500mAh / 80W有线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '7560mAh'),
    summary = IF(BINARY summary = BINARY '2026年Redmi主流机型，搭载联发科 天玑 8500 Ultra与6.59 英寸，配备7540mAh电池。',
                 '2026年Redmi主流机型，搭载联发科 天玑 8500 Ultra与6.59 英寸，配备7560mAh电池。', summary)
WHERE slug = 'redmi-turbo-5' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '7540mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4440mAh'),
    summary = IF(BINARY summary = BINARY '2020年iQOO主流机型，搭载高通 骁龙 865 5G与6.44 英寸，配备4400mAh电池。',
                 '2020年iQOO主流机型，搭载高通 骁龙 865 5G与6.44 英寸，配备4440mAh电池。', summary)
WHERE slug = 'iqoo-3' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4400mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[6].items[0].value', '6415mAh（典型值）')
WHERE d.slug = 'oneplus-ace-5' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[6].title' = '电池与续航'
  AND s.sections->>'$[6].items[0].label' = '电池容量'
  AND BINARY s.sections->>'$[6].items[0].value' = BINARY '6400mAh大电池';

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '6800mAh（全球官网） / 5200mAh（欧洲版）'),
    summary = IF(BINARY summary = BINARY '2025年一加主流机型，搭载高通 骁龙 8s Gen 3与6.83 英寸，配备6800mAh电池。',
                 '一加 Nord 5 搭载高通骁龙 8s Gen 3，电池容量依销售地区而异。', summary)
WHERE slug = 'oneplus-nord-5' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '6800mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[3].items[0].value', '6800mAh（全球官网） / 5200mAh（欧洲版）')
WHERE d.slug = 'oneplus-nord-5' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[3].title' = '电池与续航'
  AND s.sections->>'$[3].items[0].label' = '类型'
  AND BINARY s.sections->>'$[3].items[0].value' = BINARY '5200 mAh';

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4600mAh（8GB 版） / 4880mAh（12GB 版） / 66W有线'),
    summary = IF(BINARY summary = BINARY '2022年华为主流机型，搭载高通 骁龙 888 4G与7.8 英寸，配备4880mAh电池。',
                 '华为 Mate Xs 2 搭载高通骁龙 888 4G，8GB 和 12GB 版分别配备4600mAh和4880mAh电池。', summary)
WHERE slug = 'huawei-mate-xs-2' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4880mAh / 66W有线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[6].items[1].value', '4600mAh（8GB 版） / 4880mAh（12GB 版）')
WHERE d.slug = 'huawei-mate-xs-2' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[6].title' = '电池与续航'
  AND s.sections->>'$[6].items[1].label' = '电池容量'
  AND BINARY s.sections->>'$[6].items[1].value' = BINARY '4600mAh大电池';

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4400mAh / 66W有线')
WHERE slug = 'huawei-nova-flip' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4440mAh / 66W有线'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4400mAh')
WHERE slug = 'huawei-nova-flip-s' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4440mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[6].items[1].value', '4780mAh（典型值） / 4665mAh（额定值）')
WHERE d.slug = 'xiaomi-mix-flip' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[6].title' = '电池与续航'
  AND s.sections->>'$[6].items[1].label' = '电池容量'
  AND BINARY s.sections->>'$[6].items[1].value' = BINARY '4665mAh大电池';

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[3].items[0].value', '4610 mAh')
WHERE d.slug = 'motorola-edge-30-ultra' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[3].title' = '电池与续航'
  AND s.sections->>'$[3].items[0].label' = '类型'
  AND BINARY s.sections->>'$[3].items[0].value' = BINARY '5000 mAh';

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '4600mAh（240W 版） / 5240mAh（150W 版）')
WHERE slug = 'realme-gt5' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '4600mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[5].items[0].value', '4600mAh（240W 版） / 5240mAh（150W 版）')
WHERE d.slug = 'realme-gt5' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[5].title' = '电池与续航'
  AND s.sections->>'$[5].items[0].label' = '电池与续航'
  AND BINARY s.sections->>'$[5].items[0].value' = BINARY '5240 mAh Lithium-Polymer';

UPDATE device_detail_specs s JOIN devices d ON d.id = s.device_id
SET s.sections = JSON_SET(s.sections, '$[6].items[1].value', '7500mAh')
WHERE d.slug = 'redmagic-11-pro-plus' AND d.category = 'phones' AND d.deleted = 0 AND s.source_type = 'reference'
  AND s.sections->>'$[6].title' = '电池与续航'
  AND s.sections->>'$[6].items[1].label' = '电池容量'
  AND BINARY s.sections->>'$[6].items[1].value' = BINARY '7501mAh大电池';

UPDATE devices d
SET specs = JSON_SET(specs, '$."电池容量"', '8600mAh（国行超级版） / 7000mAh（国际版）'),
    summary = IF(BINARY summary = BINARY '2026年荣耀主流机型，搭载高通 骁龙 7 Gen 4与6.57 英寸，配备8600mAh电池。',
                 '荣耀 600 国行超级版配备8600mAh电池，国际版为7000mAh。', summary)
WHERE slug = 'honor-600' AND category = 'phones' AND deleted = 0
  AND BINARY specs->>'$."电池容量"' = BINARY '8600mAh'
  AND NOT EXISTS (SELECT 1 FROM device_corrections c WHERE c.device_id = d.id
                  AND c.status = 'APPROVED' AND c.field_key IN ('specs.电池容量', 'summary'));

COMMIT;
