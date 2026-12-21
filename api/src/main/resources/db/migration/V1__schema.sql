-- 库存计划系统：表结构。时间列 DATETIME(3) 存 UTC，值一律由应用写入（不用数据库时间函数与列默认值）。

CREATE TABLE planner (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  login_name VARCHAR(32) NOT NULL,
  display_name VARCHAR(32) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_planner_login (login_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE store (
  code VARCHAR(16) NOT NULL PRIMARY KEY,
  name VARCHAR(64) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE product (
  code VARCHAR(16) NOT NULL PRIMARY KEY,
  name VARCHAR(128) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE store_product (
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  current_stock INT NOT NULL,
  PRIMARY KEY (store_code, product_code),
  CONSTRAINT fk_sp_store FOREIGN KEY (store_code) REFERENCES store (code),
  CONSTRAINT fk_sp_product FOREIGN KEY (product_code) REFERENCES product (code),
  CONSTRAINT ck_sp_stock CHECK (current_stock >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE demand_forecast (
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  forecast_date DATE NOT NULL,
  quantity INT NOT NULL,
  PRIMARY KEY (store_code, product_code, forecast_date),
  KEY idx_df_date (forecast_date),
  CONSTRAINT ck_df_qty CHECK (quantity >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_head (
  id TINYINT NOT NULL PRIMARY KEY,
  current_version INT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE param_version (
  version_no INT NOT NULL PRIMARY KEY,
  created_at DATETIME(3) NOT NULL,
  created_by_id BIGINT NULL,
  created_by_name VARCHAR(32) NOT NULL,
  source_type ENUM('SEED','SINGLE','IMPORT','TEST_RESET') NOT NULL,
  import_id BIGINT NULL,
  source_summary VARCHAR(255) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_current (
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  safety_days SMALLINT NOT NULL,
  cycle_days SMALLINT NOT NULL,
  moq INT NOT NULL,
  last_version_no INT NOT NULL,
  updated_by_name VARCHAR(32) NULL,
  updated_at DATETIME(3) NULL,
  PRIMARY KEY (store_code, product_code),
  CONSTRAINT fk_pc_sp FOREIGN KEY (store_code, product_code) REFERENCES store_product (store_code, product_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_revision (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  version_no INT NOT NULL,
  safety_days SMALLINT NULL,
  cycle_days SMALLINT NULL,
  moq INT NULL,
  before_safety_days SMALLINT NULL,
  before_cycle_days SMALLINT NULL,
  before_moq INT NULL,
  changed_by_id BIGINT NULL,
  changed_by_name VARCHAR(32) NOT NULL,
  changed_at DATETIME(3) NOT NULL,
  source_type ENUM('SEED','SINGLE','IMPORT','TEST_RESET') NOT NULL,
  import_id BIGINT NULL,
  import_file_name VARCHAR(255) NULL,
  import_row_no INT NULL,
  KEY idx_pr_sp_ver (store_code, product_code, version_no),
  KEY idx_pr_ver (version_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_import (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  file_name VARCHAR(255) NOT NULL,
  object_key VARCHAR(512) NULL,
  imported_by_id BIGINT NULL,
  imported_by_name VARCHAR(32) NOT NULL,
  imported_at DATETIME(3) NOT NULL,
  status ENUM('APPLIED','NO_CHANGE','REJECTED') NOT NULL,
  reject_code VARCHAR(32) NULL,
  data_row_count INT NULL,
  error_row_count INT NULL,
  error_count INT NULL,
  created_count INT NULL,
  updated_count INT NULL,
  unchanged_count INT NULL,
  version_before INT NOT NULL,
  version_after INT NULL,
  KEY idx_pi_at (imported_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE param_import_error (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  import_id BIGINT NOT NULL,
  row_no INT NOT NULL,
  store_code VARCHAR(64) NULL,
  product_code VARCHAR(64) NULL,
  column_name VARCHAR(32) NOT NULL,
  reason VARCHAR(255) NOT NULL,
  raw_value VARCHAR(255) NULL,
  KEY idx_pie_import (import_id),
  CONSTRAINT fk_pie_import FOREIGN KEY (import_id) REFERENCES param_import (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE calc_trigger_lock (
  id TINYINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

CREATE TABLE calc_batch (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  batch_no VARCHAR(16) NOT NULL,
  trigger_type ENUM('SCHEDULED','MANUAL') NOT NULL,
  triggered_by_id BIGINT NULL,
  triggered_by_name VARCHAR(32) NULL,
  powerjob_instance_id BIGINT NULL,
  status ENUM('QUEUED','RUNNING','SUCCEEDED','FAILED','SKIPPED') NOT NULL,
  started_at DATETIME(3) NOT NULL,
  completed_at DATETIME(3) NULL,
  calc_date DATE NULL,
  param_version_no INT NULL,
  missing_param_count INT NULL,
  participating_count INT NULL,
  suggestion_count INT NULL,
  failure_code ENUM('TIMEOUT','CALC_ERROR') NULL,
  skipped_because_batch_no VARCHAR(16) NULL,
  active_slot TINYINT GENERATED ALWAYS AS (IF(status IN ('QUEUED','RUNNING'), 1, NULL)) STORED,
  UNIQUE KEY uk_cb_no (batch_no),
  UNIQUE KEY uk_cb_pj (powerjob_instance_id),
  UNIQUE KEY uk_cb_active (active_slot),
  KEY idx_cb_started (started_at),
  KEY idx_cb_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE suggestion (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  batch_id BIGINT NOT NULL,
  store_code VARCHAR(16) NOT NULL,
  product_code VARCHAR(16) NOT NULL,
  current_stock INT NOT NULL,
  forecast_from DATE NOT NULL,
  forecast_to DATE NOT NULL,
  forecast_sum INT NOT NULL,
  avg_daily_demand DECIMAL(12,4) NOT NULL,
  safety_days SMALLINT NOT NULL,
  cycle_days SMALLINT NOT NULL,
  moq INT NOT NULL,
  suggested_stock INT NOT NULL,
  suggested_qty INT NOT NULL,
  moq_applied BOOLEAN NOT NULL,
  adjusted_qty INT NULL,
  status ENUM('PENDING','ADJUSTED','CONFIRMED') NOT NULL,
  confirmed_qty INT NULL,
  confirmed_by_id BIGINT NULL,
  confirmed_by_name VARCHAR(32) NULL,
  confirmed_at DATETIME(3) NULL,
  UNIQUE KEY uk_sg_batch_sp (batch_id, store_code, product_code),
  CONSTRAINT fk_sg_batch FOREIGN KEY (batch_id) REFERENCES calc_batch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE suggestion_adjustment (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  suggestion_id BIGINT NOT NULL,
  before_qty INT NOT NULL,
  after_qty INT NOT NULL,
  adjusted_by_id BIGINT NULL,
  adjusted_by_name VARCHAR(32) NOT NULL,
  adjusted_at DATETIME(3) NOT NULL,
  KEY idx_sa_sg (suggestion_id),
  CONSTRAINT fk_sa_sg FOREIGN KEY (suggestion_id) REFERENCES suggestion (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE export_file (
  id CHAR(36) NOT NULL PRIMARY KEY,
  batch_id BIGINT NOT NULL,
  store_code VARCHAR(16) NULL,
  keyword VARCHAR(64) NULL,
  status_filter VARCHAR(16) NULL,
  filters_text VARCHAR(255) NOT NULL,
  row_count INT NOT NULL,
  file_name VARCHAR(128) NOT NULL,
  object_key VARCHAR(512) NOT NULL,
  created_by_id BIGINT NULL,
  created_by_name VARCHAR(32) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  expires_at DATETIME(3) NOT NULL,
  CONSTRAINT fk_ef_batch FOREIGN KEY (batch_id) REFERENCES calc_batch (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

INSERT INTO calc_trigger_lock (id) VALUES (1);
