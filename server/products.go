package main

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

func productsHandler(c *echo.Context) error {

	type product struct {
		product_id int
		barcode    string
		name       string
		typea      string
		price      int
		unit       string
	}
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var emails []string
	rows, err := db.QueryContext(ctx, "SELECT product_id, barcode, name, type AS typea, unit, price FROM products;")
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var email string
		err = rows.Scan(&email)
		if err != nil {
			break
		}
		emails = append(emails, email)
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
	fmt.Println(emails)
	return c.JSON(http.StatusOK, emails)
}
