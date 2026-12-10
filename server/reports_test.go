package main

import (
	"net/http"
	"testing"
)

func TestProblemReports(t *testing.T) {
	tc := newTestClient(t)
	var up map[string]string
	tc.json(worker, http.MethodPost, "/api/task-photos", tinyJPEG, http.StatusCreated, &up)

	var r ReportJSON
	tc.json(worker, http.MethodPost, "/api/areas/1/reports", map[string]any{"description": " Leaking tap ", "photoId": up["photoId"]}, http.StatusCreated, &r)
	if r.Description != "Leaking tap" || r.PhotoID == nil || r.ReportedBy != "Bob Johnson" || r.Resolved {
		t.Fatalf("%+v", r)
	}
	if k := kinds(inbox(t, tc, manager)); k["problem_reported"] != 1 {
		t.Fatalf("manager %+v", k)
	}
	// Someone else's photo, an empty text or an unknown area are refused.
	tc.json(worker2, http.MethodPost, "/api/areas/1/reports", map[string]any{"description": "x", "photoId": up["photoId"]}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/areas/1/reports", map[string]any{"description": "  "}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/areas/99999/reports", map[string]any{"description": "x"}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/areas/1/reports", map[string]any{"description": "Bin broken"}, http.StatusCreated, nil)

	tc.json(worker, http.MethodPost, "/api/reports/"+r.ID+"/resolve", nil, http.StatusForbidden, nil)
	tc.json(manager, http.MethodPost, "/api/reports/"+r.ID+"/resolve", nil, http.StatusOK, &r)
	if !r.Resolved || r.ResolvedBy == nil {
		t.Fatalf("%+v", r)
	}
	tc.json(manager, http.MethodPost, "/api/reports/"+r.ID+"/resolve", nil, http.StatusNotFound, nil)

	var list []ReportJSON
	tc.json(worker2, http.MethodGet, "/api/areas/1/reports", nil, http.StatusOK, &list)
	if len(list) != 2 || list[0].Description != "Bin broken" || list[0].Resolved || !list[1].Resolved {
		t.Fatalf("open first: %+v", list)
	}
}
