package main

import (
	"context"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

func areasHandler(c *echo.Context) error {

	type Slot struct {
		Area_id int     `json:"-"`
		Slot    string  `json:"slot"`
		Name    *string `json:"name"`
		Rfid    *string `json:"rfid"`
	}

	type Product struct {
		Area_id    int    `json:"-"`
		Product_id int    `json:"product_id"`
		Name       string `json:"name"`
		Typea      string `json:"type"`
	}

	type area struct {
		Area_id  int       `json:"area_id"`
		Name     string    `json:"name"`
		Slots    []Slot    `json:"slots"`
		Products []Product `json:"products"`
	}

	// AREAS
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var areas []area
	rows, err := Db.QueryContext(ctx, "SELECT area_id, name FROM areas;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var area area
		area.Slots = []Slot{}
		area.Products = []Product{}
		err = rows.Scan(&area.Area_id, &area.Name)
		if err != nil {
			break
		}
		areas = append(areas, area)
	}
	// Check for errors during rows "Close".
	// This may be more important if multiple statements are executed
	// in a single batch and rows were written as well as read.
	if closeErr := rows.Close(); closeErr != nil {
		return c.String(http.StatusInternalServerError, closeErr.Error())
	}

	// Check for row scan error.
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	// Check for errors during row iteration.
	if err = rows.Err(); err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}
	// PRODUCTS
	ctx, cancel = context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	rows, err = Db.QueryContext(ctx, "SELECT a.area_id, a.product_id, p.name, p.type AS typea FROM areas_supplies AS a LEFT JOIN products AS p ON p.product_id = a.product_id;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var product Product
		err = rows.Scan(&product)
		if err != nil {
			break
		}
		for i := range areas {
			if areas[i].Area_id == product.Area_id {
				areas[i].Products = append(areas[i].Products, product)
			}
		}
	}

	// Check for errors during rows "Close".
	// This may be more important if multiple statements are executed
	// in a single batch and rows were written as well as read.
	if closeErr := rows.Close(); closeErr != nil {
		return c.String(http.StatusInternalServerError, closeErr.Error())
	}

	// Check for row scan error.
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	// Check for errors during row iteration.
	if err = rows.Err(); err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}
	// PRODUCTS
	ctx, cancel = context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	rows, err = Db.QueryContext(ctx, "SELECT area_id, CONCAT(p.spot, '.', set) AS slot, s.name, s.rfid FROM spots AS p RIGHT JOIN sets AS s ON p.spot = s.spot;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var Slot Slot
		err = rows.Scan(&Slot.Area_id, &Slot.Slot, &Slot.Name, &Slot.Rfid)
		if err != nil {
			break
		}
		for i := range areas {
			if areas[i].Area_id == Slot.Area_id {
				areas[i].Slots = append(areas[i].Slots, Slot)
			}
		}
	}
	// Check for errors during rows "Close".
	// This may be more important if multiple statements are executed
	// in a single batch and rows were written as well as read.
	if closeErr := rows.Close(); closeErr != nil {
		return c.String(http.StatusInternalServerError, closeErr.Error())
	}

	// Check for row scan error.
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	// Check for errors during row iteration.
	if err = rows.Err(); err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	return c.JSON(http.StatusOK, areas)
}
