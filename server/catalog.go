package main

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5/pgconn"
	"github.com/labstack/echo/v5"
)

// JSON shapes from backlog/API_CONTRACT.md (#4–#6b, #14, #15, #18).

type ProductJSON struct {
	ID          string  `json:"id"`
	Barcode     string  `json:"barcode"`
	Name        string  `json:"name"`
	Description string  `json:"description"`
	Stock       int     `json:"stock"`
	Details     string  `json:"details"`
	ImageURL    *string `json:"imageUrl"`
	// Part 9: below MinStock the product is low stock; SuggestedQuantity only in GET /products/low-stock.
	MinStock          int  `json:"minStock"`
	SuggestedQuantity *int `json:"suggestedQuantity,omitempty"`
}

type KeyRingJSON struct {
	ID      string  `json:"id"`
	Name    string  `json:"name"`
	Info    string  `json:"info"`
	Kind    string  `json:"kind"` // NfcRing | VaultMaster
	NfcTag  *string `json:"nfcTag"`
	Present bool    `json:"present"`
}

type AreaJSON struct {
	ID          string        `json:"id"`
	Name        string        `json:"name"`
	Zone        string        `json:"zone"`
	Category    string        `json:"category"`
	LastCleaned string        `json:"lastCleaned"`
	Chemicals   []string      `json:"chemicals"`
	KeyRings    []KeyRingJSON `json:"keyRings"`
	// Today's checklist progress (part 6).
	TasksDone  int `json:"tasksDone"`
	TasksTotal int `json:"tasksTotal"`
}

type KeyItemJSON struct {
	ID           string  `json:"id"`
	Name         string  `json:"name"`
	Tag          string  `json:"tag"`
	Area         string  `json:"area"`
	AreaID       string  `json:"areaId"`
	CheckedOutBy *string `json:"checkedOutBy"`
	// Part 10: when the open checkout started, and whether it is overdue (see overdueSQL).
	CheckedOutAt *string `json:"checkedOutAt"`
	Overdue      bool    `json:"overdue"`
}

func productID(id int) string { return fmt.Sprintf("PRD-%d", id) }

const productColumns = `p.product_id, TRIM(COALESCE(p.barcode, '')), p.name, COALESCE(p.details, ''),
	COALESCE(p.stock, 0), COALESCE(p.unit, ''), COALESCE(p.type, ''), COALESCE(p.price::float8, 0), p.min_stock`

func scanProduct(row interface{ Scan(...any) error }) (ProductJSON, error) {
	var (
		id        int
		p         ProductJSON
		unit, typ string
		price     float64
	)
	if err := row.Scan(&id, &p.Barcode, &p.Name, &p.Description, &p.Stock, &unit, &typ, &price, &p.MinStock); err != nil {
		return p, err
	}
	p.ID = productID(id)
	p.Details = productDetails(unit, typ, price)
	return p, nil
}

func productDetails(unit, typ string, price float64) string {
	var parts []string
	if unit != "" {
		parts = append(parts, "Unit: "+unit)
	}
	if typ != "" {
		parts = append(parts, "Type: "+typ)
	}
	if price > 0 {
		parts = append(parts, fmt.Sprintf("Price: %.2f €", price))
	}
	return strings.Join(parts, " · ")
}

func queryProducts(ctx context.Context, where string, args ...any) ([]ProductJSON, error) {
	rows, err := Db.QueryContext(ctx, "SELECT "+productColumns+" FROM products p "+where, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []ProductJSON{}
	for rows.Next() {
		p, err := scanProduct(rows)
		if err != nil {
			return nil, err
		}
		list = append(list, p)
	}
	return list, rows.Err()
}

// GET /api/products?query=&status=
func getProductsHandler(c *echo.Context) error {
	query := strings.TrimSpace(c.QueryParam("query"))
	status := c.QueryParam("status")
	if len(query) > 100 {
		return httpErr(http.StatusBadRequest, "query is too long")
	}
	var stockRule string
	switch status {
	case "":
	case "InStock":
		stockRule = " AND COALESCE(p.stock, 0) > 0 AND COALESCE(p.stock, 0) >= p.min_stock"
	case "LowStock":
		stockRule = " AND COALESCE(p.stock, 0) > 0 AND COALESCE(p.stock, 0) < p.min_stock"
	case "OutOfStock":
		stockRule = " AND COALESCE(p.stock, 0) <= 0"
	default:
		return httpErr(http.StatusBadRequest, "status must be InStock, LowStock or OutOfStock")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	list, err := queryProducts(ctx, `WHERE ($1 = '' OR p.name ILIKE '%' || $1 || '%' OR COALESCE(p.details, '') ILIKE '%' || $1 || '%'
		OR COALESCE(p.barcode, '') ILIKE '%' || $1 || '%' OR ('PRD-' || p.product_id) ILIKE '%' || $1 || '%')`+stockRule+
		` ORDER BY p.name`, escapeLike(query))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, list)
}

// escapeLike makes % and _ in user input match literally.
func escapeLike(s string) string {
	return strings.NewReplacer(`\`, `\\`, `%`, `\%`, `_`, `\_`).Replace(s)
}

// GET /api/products/:id
func getProductHandler(c *echo.Context) error {
	id, err := pathID(c, "id", "PRD-")
	if err != nil {
		return err
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	p, err := scanProduct(Db.QueryRowContext(ctx, "SELECT "+productColumns+" FROM products p WHERE p.product_id = $1", id))
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown product")
	}
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, p)
}

// normalizeBarcode follows the app: digits only, 12-digit UPC-A gets a leading 0.
func normalizeBarcode(raw string) string {
	var b strings.Builder
	for _, r := range raw {
		if r >= '0' && r <= '9' {
			b.WriteRune(r)
		} else if r != ' ' && r != '-' {
			return ""
		}
	}
	code := b.String()
	if len(code) == 12 {
		code = "0" + code
	}
	if len(code) != 8 && len(code) != 13 {
		return ""
	}
	return code
}

// GET /api/products/barcode/:barcode
func getProductByBarcodeHandler(c *echo.Context) error {
	code := normalizeBarcode(c.Param("barcode"))
	if code == "" {
		return httpErr(http.StatusNotFound, "unknown barcode")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	p, err := scanProduct(Db.QueryRowContext(ctx, "SELECT "+productColumns+" FROM products p WHERE TRIM(p.barcode) = $1", code))
	if errors.Is(err, sql.ErrNoRows) {
		return httpErr(http.StatusNotFound, "unknown barcode")
	}
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, p)
}

type newProductRequest struct {
	Barcode     string `json:"barcode"`
	Name        string `json:"name"`
	Description string `json:"description"`
	Stock       int    `json:"stock"`
}

// POST /api/products
func createProductHandler(c *echo.Context) error {
	var req newProductRequest
	if err := bindJSON(c, &req); err != nil {
		return err
	}
	code := normalizeBarcode(req.Barcode)
	name := strings.TrimSpace(req.Name)
	desc := strings.TrimSpace(req.Description)
	switch {
	case code == "":
		return httpErr(http.StatusBadRequest, "barcode must be 8 or 13 digits")
	case name == "" || len([]rune(name)) > 50:
		return httpErr(http.StatusBadRequest, "name must be 1–50 characters")
	case len([]rune(desc)) > 250:
		return httpErr(http.StatusBadRequest, "description must be at most 250 characters")
	case req.Stock < 0 || req.Stock > 1_000_000:
		return httpErr(http.StatusBadRequest, "stock must be 0 or more")
	}
	ctx, cancel := dbCtx(c)
	defer cancel()
	var id int
	err := Db.QueryRowContext(ctx, `INSERT INTO products (barcode, name, details, stock)
		SELECT $1::text, $2::text, NULLIF($3::text, ''), $4::int
		WHERE NOT EXISTS (SELECT 1 FROM products WHERE TRIM(barcode) = $1::text)
		RETURNING product_id`, code, name, desc, req.Stock).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) || isUniqueViolation(err) {
		return httpErr(http.StatusConflict, "barcode already exists")
	}
	if err != nil {
		return internalError(c, err)
	}
	p, err := scanProduct(Db.QueryRowContext(ctx, "SELECT "+productColumns+" FROM products p WHERE p.product_id = $1", id))
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusCreated, p)
}

func isUniqueViolation(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == "23505"
}

// ---- Areas ----

// GET /api/areas
func getAreasHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	areas, err := loadAreas(ctx)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, areas)
}

func loadAreas(ctx context.Context) ([]AreaJSON, error) {
	rows, err := Db.QueryContext(ctx, `
		SELECT a.area_id, a.name, COALESCE(NULLIF(a.code, ''), a.addrees_city, ''), COALESCE(cl.name, ''),
		       (SELECT max(au.created_at) FROM audits au WHERE au.area_id = a.area_id),
		       (SELECT count(*) FROM area_tasks t JOIN task_runs r ON r.task_id = t.task_id AND r.run_date = current_date
		        WHERE t.area_id = a.area_id AND t.active),
		       (SELECT count(*) FROM area_tasks t WHERE t.area_id = a.area_id AND t.active)
		FROM areas a LEFT JOIN clients cl ON cl.client_id = a.client_id
		ORDER BY a.area_id`)
	if err != nil {
		return nil, err
	}
	areas := []AreaJSON{}
	index := map[int]int{}
	for rows.Next() {
		var (
			id   int
			a    AreaJSON
			last sql.NullTime
		)
		if err := rows.Scan(&id, &a.Name, &a.Zone, &a.Category, &last, &a.TasksDone, &a.TasksTotal); err != nil {
			rows.Close()
			return nil, err
		}
		a.ID = fmt.Sprint(id)
		a.LastCleaned = lastCleanedText(last)
		a.Chemicals = []string{}
		a.KeyRings = []KeyRingJSON{}
		index[id] = len(areas)
		areas = append(areas, a)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}

	rows, err = Db.QueryContext(ctx, `SELECT s.area_id, p.name FROM areas_supplies s JOIN products p ON p.product_id = s.product_id ORDER BY p.name`)
	if err != nil {
		return nil, err
	}
	for rows.Next() {
		var areaID int
		var name string
		if err := rows.Scan(&areaID, &name); err != nil {
			rows.Close()
			return nil, err
		}
		if i, ok := index[areaID]; ok {
			areas[i].Chemicals = append(areas[i].Chemicals, name)
		}
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}

	keys, err := loadKeySets(ctx, "")
	if err != nil {
		return nil, err
	}
	for _, k := range keys {
		var areaID int
		fmt.Sscan(k.AreaID, &areaID)
		i, ok := index[areaID]
		if !ok {
			continue
		}
		ring := KeyRingJSON{ID: k.ID, Name: k.Name, Kind: "VaultMaster", Present: k.CheckedOutBy == nil, Info: k.slotInfo}
		if k.Tag != "" {
			tag := k.Tag
			ring.Kind = "NfcRing"
			ring.NfcTag = &tag
			ring.Info = "Tag: " + tag + " • " + k.slotInfo
		}
		areas[i].KeyRings = append(areas[i].KeyRings, ring)
	}
	return areas, nil
}

func lastCleanedText(t sql.NullTime) string {
	if !t.Valid {
		return "No audit logged yet"
	}
	return "Cleaned " + agoText(time.Since(t.Time))
}

// agoText: "just now", "25m ago", "3h ago", "2d ago".
func agoText(d time.Duration) string {
	switch {
	case d < time.Minute:
		return "just now"
	case d < time.Hour:
		return fmt.Sprintf("%dm ago", int(d.Minutes()))
	case d < 48*time.Hour:
		return fmt.Sprintf("%dh ago", int(d.Hours()))
	default:
		return fmt.Sprintf("%dd ago", int(d.Hours()/24))
	}
}

// GET /api/areas/stats
func getAreaStatsHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	var stats struct {
		ActiveZones int `json:"activeZones"`
		Chemicals   int `json:"chemicals"`
		KeysOut     int `json:"keysOut"`
	}
	err := Db.QueryRowContext(ctx, `SELECT
		(SELECT count(*) FROM areas),
		(SELECT count(DISTINCT product_id) FROM areas_supplies),
		(SELECT count(*) FROM key_checkouts WHERE returned_at IS NULL)`).Scan(&stats.ActiveZones, &stats.Chemicals, &stats.KeysOut)
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, stats)
}

// ---- Key sets ----

// keySet is a row of Juan's `sets` table: one physical key ring (holding the keys in `keys`).
type keySet struct {
	KeyItemJSON
	slotInfo string
}

// loadKeySets returns key sets; extra is an optional SQL condition on st (sets) with no parameters.
func loadKeySets(ctx context.Context, extra string, args ...any) ([]keySet, error) {
	where := ""
	if extra != "" {
		where = "WHERE " + extra
	}
	rows, err := Db.QueryContext(ctx, `
		SELECT st.set_id, st.name, COALESCE(st.spot, 0), COALESCE(st.set, 0),
		       COALESCE(st.nfc_uid, st.rfid, ''), COALESCE(a.name, ''), COALESCE(a.area_id, 0),
		       open.name, open.checked_out_at, COALESCE(open.overdue, false)
		FROM sets st
		LEFT JOIN LATERAL (SELECT u.name, kc.checked_out_at, `+overdueSQL("kc", "localtimestamp")+` AS overdue
		                   FROM key_checkouts kc JOIN users u ON u.user_id = kc.user_id
		                   WHERE kc.set_id = st.set_id AND kc.returned_at IS NULL LIMIT 1) open ON true
		LEFT JOIN spots sp ON sp.spot = st.spot
		LEFT JOIN areas a ON a.area_id = sp.area_id
		`+where+`
		ORDER BY st.spot, st.set, st.set_id`, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []keySet{}
	for rows.Next() {
		var (
			k            keySet
			id, areaID   int
			spot, setNo  int
			name, holder sql.NullString
			since        sql.NullTime
		)
		if err := rows.Scan(&id, &name, &spot, &setNo, &k.Tag, &k.Area, &areaID, &holder, &since, &k.Overdue); err != nil {
			return nil, err
		}
		k.ID = fmt.Sprint(id)
		k.AreaID = fmt.Sprint(areaID)
		k.slotInfo = fmt.Sprintf("Slot %d.%d", spot, setNo)
		k.Name = strings.TrimSpace(name.String)
		if k.Name == "" {
			k.Name = fmt.Sprintf("Key set %d.%d", spot, setNo)
		}
		if holder.Valid {
			h := holder.String
			k.CheckedOutBy = &h
		}
		if since.Valid {
			t := isoTime(since.Time)
			k.CheckedOutAt = &t
		}
		list = append(list, k)
	}
	return list, rows.Err()
}

func keyItems(sets []keySet) []KeyItemJSON {
	out := make([]KeyItemJSON, len(sets))
	for i, s := range sets {
		out[i] = s.KeyItemJSON
	}
	return out
}

// GET /api/keys
func getKeysHandler(c *echo.Context) error {
	ctx, cancel := dbCtx(c)
	defer cancel()
	sets, err := loadKeySets(ctx, "")
	if err != nil {
		return internalError(c, err)
	}
	return c.JSON(http.StatusOK, keyItems(sets))
}
