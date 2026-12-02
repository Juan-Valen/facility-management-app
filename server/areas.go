package main

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

func areasHandler(c *echo.Context) error {

	type slot struct {
		slot string
		name string
	}

	type area struct {
		area_id int
		name    string
		slots   []slot
	}
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var areas []area
	rows, err := db.QueryContext(ctx, "SELECT area_id, name FROM areas AS a;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var area area
		err = rows.Scan(&area)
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
	fmt.Println(areas)
	return c.JSON(http.StatusOK, areas)
}
