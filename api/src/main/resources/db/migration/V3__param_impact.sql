-- 参数影响分析（Feature 002）：影响预览与导入记录的两个新结果。时间列 DATETIME(3) 存 UTC，值一律由应用写入。

ALTER TABLE param_import
  MODIFY status ENUM('APPLIED','NO_CHANGE','REJECTED','PENDING_CONFIRM','CANCELLED') NOT NULL;

CREATE TABLE param_preview (
  id CHAR(36) NOT NULL PRIMARY KEY,
  kind ENUM('SINGLE','IMPORT') NOT NULL,
  status ENUM('PENDING','CONFIRMED','CANCELLED','SUPERSEDED') NOT NULL,
  planner_id BIGINT NOT NULL,
  planner_name VARCHAR(32) NOT NULL,
  session_key CHAR(64) NOT NULL,
  base_version INT NOT NULL,
  import_id BIGINT NULL,
  store_code VARCHAR(16) NULL,
  product_code VARCHAR(16) NULL,
  compare_batch_id BIGINT NULL,
  created_at DATETIME(3) NOT NULL,
  decided_at DATETIME(3) NULL,
  version_after INT NULL,
  result_json MEDIUMTEXT NULL,
  KEY idx_pp_import (import_id),
  KEY idx_pp_planner (planner_id, created_at),
  CONSTRAINT fk_pp_import FOREIGN KEY (import_id) REFERENCES param_import (id),
  CONSTRAINT fk_pp_batch FOREIGN KEY (compare_batch_id) REFERENCES calc_batch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_preview_item (
  preview_id CHAR(36) NOT NULL,
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  row_no INT NULL,
  before_safety_days SMALLINT NULL,
  before_cycle_days SMALLINT NULL,
  before_moq INT NULL,
  safety_days SMALLINT NOT NULL,
  cycle_days SMALLINT NOT NULL,
  moq INT NOT NULL,
  in_batch BOOLEAN NOT NULL,
  batch_safety_days SMALLINT NULL,
  batch_cycle_days SMALLINT NULL,
  batch_moq INT NULL,
  current_stock INT NULL,
  suggested_stock_before INT NULL,
  suggested_stock_after INT NULL,
  qty_before INT NULL,
  qty_after INT NULL,
  qty_changed BOOLEAN NOT NULL,
  suggestion_status VARCHAR(16) NULL,
  PRIMARY KEY (preview_id, store_code, product_code),
  CONSTRAINT fk_ppi_preview FOREIGN KEY (preview_id) REFERENCES param_preview (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
