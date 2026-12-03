package main

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

func keysHandler(c *echo.Context) error {
	type slot struct {
		Slot string
		Rfid *string
		Name *string
		Keys int
	}
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var slots []slot
	rows, err := Db.QueryContext(ctx, "SELECT CONCAT(s.spot,'.',s.set) AS slot, s.rfid, s.name, COUNT(k.key_id) AS keys FROM sets AS s LEFT JOIN keys AS k ON k.set_id = s.set_id GROUP BY s.spot, s.set, s.rfid, s.name;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var slot slot
		err = rows.Scan(&slot.Slot, &slot.Rfid, &slot.Name, &slot.Keys)
		if err != nil {
			break
		}
		slots = append(slots, slot)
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
	fmt.Println(slots)
	return c.JSON(http.StatusOK, slots)
}

func availableSpotsHandler(c *echo.Context) error {
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var spots []int
	rows, err := Db.QueryContext(ctx, "WITH available_spots AS ( SELECT generate_series(1, MAX(spot) + 10) AS available_spots FROM spots) SELECT available_spots FROM available_spots WHERE available_spots NOT IN ( SELECT spot FROM spots);")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var spot int
		err = rows.Scan(&spot)
		if err != nil {
			break
		}
		spots = append(spots, spot)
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
	fmt.Println(spots)
	return c.JSON(http.StatusOK, spots)
}
