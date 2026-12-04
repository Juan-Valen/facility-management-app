package main

import (
	"net/http"
	"testing"
	"time"
)

var tinyJPEG = []byte{0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F', 0x00, 0xFF, 0xD9}

func TestChecklistTickUntickAndProgress(t *testing.T) {
	tc := newTestClient(t)
	var list ChecklistJSON
	tc.json(worker, http.MethodGet, "/api/areas/1/tasks", nil, http.StatusOK, &list)
	if list.Total != 5 || list.Done != 0 || list.Date != time.Now().Format("2006-01-02") {
		t.Fatalf("%+v", list)
	}
	task := list.Tasks[0].ID
	tc.json(worker, http.MethodPost, "/api/tasks/"+task+"/done", map[string]any{"note": "Bins at dock too"}, http.StatusOK, &list)
	if list.Done != 1 || list.Percent != 20 || !list.Tasks[0].Done || !list.Tasks[0].Mine || *list.Tasks[0].DoneBy != "Bob Johnson" || *list.Tasks[0].Note != "Bins at dock too" {
		t.Fatalf("%+v", list.Tasks[0])
	}
	// Ticking again (a retry, or a colleague) keeps the first person.
	tc.json(worker2, http.MethodPost, "/api/tasks/"+task+"/done", map[string]any{}, http.StatusOK, &list)
	if list.Done != 1 || *list.Tasks[0].DoneBy != "Bob Johnson" || list.Tasks[0].Mine {
		t.Fatalf("%+v", list.Tasks[0])
	}
	// Someone else can't undo it; the manager can.
	tc.json(worker2, http.MethodDelete, "/api/tasks/"+task+"/done", nil, http.StatusForbidden, nil)
	tc.json(manager, http.MethodDelete, "/api/tasks/"+task+"/done", nil, http.StatusOK, &list)
	if list.Done != 0 {
		t.Fatalf("%+v", list)
	}
	tc.json(manager, http.MethodDelete, "/api/tasks/"+task+"/done", nil, http.StatusOK, nil) // retry is fine

	// Area list shows today's progress.
	tc.json(worker, http.MethodPost, "/api/tasks/"+list.Tasks[1].ID+"/done", map[string]any{}, http.StatusOK, nil)
	var areas []AreaJSON
	tc.json(worker, http.MethodGet, "/api/areas", nil, http.StatusOK, &areas)
	if areas[0].TasksDone != 1 || areas[0].TasksTotal != 5 {
		t.Fatalf("%+v", areas[0])
	}

	tomorrow := time.Now().AddDate(0, 0, 1).Format("2006-01-02")
	tc.json(worker, http.MethodPost, "/api/tasks/"+task+"/done", map[string]any{"date": tomorrow}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/tasks/9999/done", map[string]any{}, http.StatusNotFound, nil)
	tc.json(worker, http.MethodGet, "/api/areas/999/tasks", nil, http.StatusNotFound, nil)
	tc.json(worker, http.MethodGet, "/api/areas/1/tasks?date=yesterday", nil, http.StatusBadRequest, nil)
}

func TestChecklistPhotoProof(t *testing.T) {
	tc := newTestClient(t)
	var up map[string]string
	tc.json(worker, http.MethodPost, "/api/task-photos", tinyJPEG, http.StatusCreated, &up)
	if r := tc.do(worker, http.MethodPost, "/api/task-photos", []byte("not a jpeg")); r.Code != http.StatusUnsupportedMediaType {
		t.Fatalf("png accepted: %d", r.Code)
	}
	var list ChecklistJSON
	tc.json(worker, http.MethodGet, "/api/areas/2/tasks", nil, http.StatusOK, &list)
	// Someone else's photo can't be attached.
	tc.json(worker2, http.MethodPost, "/api/tasks/"+list.Tasks[0].ID+"/done", map[string]any{"photoId": up["photoId"]}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodPost, "/api/tasks/"+list.Tasks[0].ID+"/done", map[string]any{"photoId": up["photoId"]}, http.StatusOK, &list)
	if list.Tasks[0].PhotoID == nil || *list.Tasks[0].PhotoID != up["photoId"] {
		t.Fatalf("%+v", list.Tasks[0])
	}
	r := tc.do(manager, http.MethodGet, "/api/task-photos/"+up["photoId"], nil)
	if r.Code != http.StatusOK || r.Header().Get("Content-Type") != "image/jpeg" || r.Body.Len() != len(tinyJPEG) {
		t.Fatalf("%d %s", r.Code, r.Header().Get("Content-Type"))
	}
}

func TestManagersEditTheChecklist(t *testing.T) {
	tc := newTestClient(t)
	tc.json(worker, http.MethodPost, "/api/areas/1/tasks", map[string]string{"title": "Polish taps"}, http.StatusForbidden, nil)
	var list ChecklistJSON
	tc.json(manager, http.MethodPost, "/api/areas/1/tasks", map[string]string{"title": "  Polish taps  "}, http.StatusCreated, &list)
	if list.Total != 6 || list.Tasks[5].Title != "Polish taps" {
		t.Fatalf("%+v", list)
	}
	tc.json(manager, http.MethodPost, "/api/areas/1/tasks", map[string]string{"title": " "}, http.StatusBadRequest, nil)
	tc.json(worker, http.MethodDelete, "/api/tasks/"+list.Tasks[5].ID, nil, http.StatusForbidden, nil)
	tc.json(manager, http.MethodDelete, "/api/tasks/"+list.Tasks[5].ID, nil, http.StatusNoContent, nil)
	tc.json(manager, http.MethodDelete, "/api/tasks/"+list.Tasks[5].ID, nil, http.StatusNotFound, nil)
	tc.json(manager, http.MethodGet, "/api/areas/1/tasks", nil, http.StatusOK, &list)
	if list.Total != 5 {
		t.Fatalf("%+v", list)
	}
}
