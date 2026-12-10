package main

import (
	"context"
	"database/sql"
	"errors"
	"net/http"
	"regexp"
	"strings"

	"github.com/labstack/echo/v5"
)

var (
	// A real tag UID: hex bytes (NTAG215 = 7 bytes = 14 hex digits).
	nfcUIDPattern = regexp.MustCompile(`^(?:[0-9A-F]{2}){4,16}$`)
	// What a lookup accepts: real UIDs and Juan's older `sets.rfid` values (e.g. "AAAA").
	tagLookupPattern = regexp.MustCompile(`^[0-9A-Z]{1,32}$`)
)

// normalizeTag uppercases and removes ":", "-" and spaces ("04:a2:3b" → "04A23B").
func normalizeTag(raw string) string {
	return strings.ToUpper(strings.NewReplacer(":", "", "-", "", " ", "").Replace(strings.TrimSpace(raw)))
}

func findKeySetByTag(ctx context.Context, uid string) (*keySet, error) {
	sets, err := loadKeySets(ctx, "upper(st.nfc_uid) = $1 OR (st.nfc_uid IS NULL AND upper(st.rfid) = $1)", uid)
	if err != nil || len(sets) == 0 {
		return nil, err
	}
	return &sets[0], nil
}

func findKeySet(ctx context.Context, id int) (*keySet, error) {
	sets, err := loadKeySets(ctx, "st.set_id = $1", id)
	if err != nil || len(sets) == 0 {
		return nil, err
	}
	return &sets[0], nil
}

// GET /api/keys/by-tag/:uid
func getKeyByTagHandler(c *echo.Context) error {
	uid := normalizeTag(c.Param("uid"))
	if !tagLookupPattern.MatchString(uid) {
		return httpErr(http.StatusBadRequest, "invalid tag")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	k, err := findKeySetByTag(ctx, uid)
	if err != nil {
		return internalError(c, err)
	}
	if k == nil {
		return httpErr(http.StatusNotFound, "unknown tag")
	}
	return c.JSON(http.StatusOK, k.KeyItemJSON)
}

type registerTagRequest struct {
	UID string `json:"uid"`
}

// PUT /api/keys/:id/tag — "scan to register": puts a tag on a key set. A tag can be on one set only.
func registerKeyTagHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "")
	if err != nil {
		return err
	}
	var req registerTagRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	uid := normalizeTag(req.UID)
	if !nfcUIDPattern.MatchString(uid) {
		return httpErr(http.StatusBadRequest, "uid must be the tag's hex UID, e.g. 04A23B1C5D6E80")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var owner sql.NullInt64
	err = Db.QueryRowContext(ctx, `SELECT set_id FROM sets WHERE upper(nfc_uid) = $1`, uid).Scan(&owner)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return internalError(c, err)
	}
	if owner.Valid && int(owner.Int64) != id {
		return httpErr(http.StatusConflict, "this tag is already registered to another key set")
	}
	res, err := Db.ExecContext(ctx, `UPDATE sets SET nfc_uid = $1 WHERE set_id = $2`, uid, id)
	if isUniqueViolation(err) {
		return httpErr(http.StatusConflict, "this tag is already registered to another key set")
	}
	if err != nil {
		return internalError(c, err)
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return httpErr(http.StatusNotFound, "unknown key set")
	}
	k, err := findKeySet(ctx, id)
	if err != nil || k == nil {
		return internalError(c, errors.Join(err, errors.New("key set vanished")))
	}
	return c.JSON(http.StatusOK, k.KeyItemJSON)
}
