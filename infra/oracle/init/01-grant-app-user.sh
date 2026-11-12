#!/bin/bash
# Runs once, when the Oracle container initialises an EMPTY data volume (never on later restarts).
#
# Responsibility split:
#   * The image creates the application user (APP_USER) in the FREEPDB1 pluggable database.
#   * This script makes the user's privileges explicit: just what Liquibase and the app need
#     (no DBA role, never SYS/SYSTEM).
#   * Liquibase (run by Spring Boot) creates all tables, sequences, constraints and indexes.
set -euo pipefail

sqlplus -s / as sysdba <<SQL
WHENEVER SQLERROR EXIT SQL.SQLCODE
ALTER SESSION SET CONTAINER = FREEPDB1;
GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE, CREATE VIEW TO ${APP_USER};
ALTER USER ${APP_USER} QUOTA UNLIMITED ON USERS;
EXIT;
SQL