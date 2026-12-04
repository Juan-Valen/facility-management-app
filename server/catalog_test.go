package main

import (
	"net/http"
	"testing"
)

func TestNormalizeBarcode(t *testing.T) {
	cases := map[string]string{
		"6430012345679":   "6430012345679",
		"643-0012 345679": "6430012345679",
		"012345678905":    "0012345678905", // UPC-A → EAN-13
		"96385074":        "96385074",      // EAN-8
		"12345":           "",
		"ABC":             "",
		"6430012345679'":  "",
	}
	for in, want := range cases {
		if got := normalizeBarcode(in); got != want {
			t.Errorf("normalizeBarcode(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestParseID(t *testing.T) {
	if id, ok := parseID("PRD-12", "PRD-"); !ok || id != 12 {
		t.Fatal(id, ok)
	}
	if id, ok := parseID("12", "PRD-"); !ok || id != 12 {
		t.Fatal(id, ok)
	}
	for _, bad := range []string{"", "0", "-3", "x1", "99999999999"} {
		if _, ok := parseID(bad, "PRD-"); ok {
			t.Errorf("parseID(%q) accepted", bad)
		}
	}
}

func TestNameFromEmail(t *testing.T) {
	if got := nameFromEmail("sarah.taylor@example.com"); got != "Sarah Taylor" {
		t.Fatal(got)
	}
}

func TestHealthAndCatalog(t *testing.T) {
	tc := newTestClient(t)
	tc.json("", http.MethodGet, "/api/health", nil, http.StatusOK, nil)

	var products []ProductJSON
	tc.json(worker, http.MethodGet, "/api/products", nil, http.StatusOK, &products)
	if len(products) != 12 {
		t.Fatalf("want 12 seeded products, got %d", len(products))
	}
	tc.json(worker, http.MethodGet, "/api/products?query=glove", nil, http.StatusOK, &products)
	if len(products) != 1 || products[0].Barcode != "6430011112227" {
		t.Fatalf("search: %+v", products)
	}
	tc.json(worker, http.MethodGet, "/api/products?status=OutOfStock", nil, http.StatusOK, &products)
	if len(products) != 1 || products[0].Stock != 0 {
		t.Fatalf("out of stock: %+v", products)
	}
	tc.json(worker, http.MethodGet, "/api/products?status=Bogus", nil, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodGet, "/api/products?query=zz%25zz", nil, http.StatusOK, &products)
	if len(products) != 0 {
		t.Fatalf("%% must match literally, got %d", len(products))
	}

	var p ProductJSON
	tc.json(worker, http.MethodGet, "/api/products/barcode/6430012345679", nil, http.StatusOK, &p)
	if p.Name != "ViroGuard Broad-Spectrum Disinfectant" || p.Stock != 18 {
		t.Fatalf("barcode lookup: %+v", p)
	}
	tc.json(worker, http.MethodGet, "/api/products/barcode/4000000000000", nil, http.StatusNotFound, nil)
	tc.json(worker, http.MethodGet, "/api/products/"+p.ID, nil, http.StatusOK, &p)
	tc.json(worker, http.MethodGet, "/api/products/PRD-9999", nil, http.StatusNotFound, nil)

	var areas []AreaJSON
	tc.json(worker, http.MethodGet, "/api/areas", nil, http.StatusOK, &areas)
	if len(areas) != 20 || len(areas[0].Chemicals) == 0 || len(areas[0].KeyRings) == 0 {
		t.Fatalf("areas: %d, first %+v", len(areas), areas[0])
	}
	var keys []KeyItemJSON
	tc.json(worker, http.MethodGet, "/api/keys", nil, http.StatusOK, &keys)
	if len(keys) != 33 || keys[0].Area == "" {
		t.Fatalf("keys: %d %+v", len(keys), keys[0])
	}
}

func TestCreateProduct(t *testing.T) {
	tc := newTestClient(t)
	var p ProductJSON
	tc.json(manager, http.MethodPost, "/api/products", map[string]any{"barcode": "0905041769960", "name": "Floor Polish", "description": "1L", "stock": 12}, http.StatusCreated, &p)
	if p.Stock != 12 || p.Barcode != "0905041769960" {
		t.Fatalf("%+v", p)
	}
	tc.json(manager, http.MethodPost, "/api/products", map[string]any{"barcode": "0905041769960", "name": "Again"}, http.StatusConflict, nil)
	tc.json(manager, http.MethodPost, "/api/products", map[string]any{"barcode": "12", "name": "X"}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPost, "/api/products", map[string]any{"barcode": "0905041769977", "name": ""}, http.StatusBadRequest, nil)
	tc.json(manager, http.MethodPost, "/api/products", map[string]any{"barcode": "0905041769977", "name": "X", "stock": -1}, http.StatusBadRequest, nil)
}

func TestDevAuthCreatesUnknownUser(t *testing.T) {
	tc := newTestClient(t)
	tc.json("new.person@weclean.fi", http.MethodGet, "/api/keys", nil, http.StatusOK, nil)
	var name, role string
	if err := Db.QueryRow(`SELECT name, role FROM users WHERE email = 'new.person@weclean.fi'`).Scan(&name, &role); err != nil {
		t.Fatal(err)
	}
	if name != "New Person" || role != RoleManager {
		t.Fatal(name, role)
	}
}
