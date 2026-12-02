package main

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/labstack/echo/v5"
)

func userIdHandler(c *echo.Context) error {
	type user struct {
		Email string `json:"email"`
	}

	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	// Create user

	var u user
	if err := c.Bind(&u); err != nil {
		return err
	}
	defer cancel()
	var user_id int
	rows, err := Db.QueryContext(ctx, "SELECT user_id FROM users WHERE email = $1;", u.Email)
	if err != nil {
		return c.String(http.StatusInternalServerError, err.Error())
	}

	for rows.Next() {
		var id int
		err = rows.Scan(&id)
		if err != nil {
			break
		}
		user_id = id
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
	fmt.Println(user_id)
	return c.JSON(http.StatusOK, user_id)
}

func emailsHandler(c *echo.Context) error {
	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	var emails []string
	rows, err := Db.QueryContext(ctx, "select email from users;")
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

func createUserHandler(c *echo.Context) error {
	type user struct {
		Email string `json:"email"`
		Name  string `json:"name"`
	}

	ctx, cancel := context.WithTimeout(c.Request().Context(), 60*time.Second)
	defer cancel()
	// Create user

	var u user
	if err := c.Bind(&u); err != nil {
		return err
	}

	// Insert user into database
	_, err := Db.ExecContext(ctx, "INSERT INTO users (email, name) VALUES ($1, $2)", u.Email, u.Name)
	if err != nil {
		fmt.Println(err)
		return c.String(http.StatusInternalServerError, err.Error())
	}
	fmt.Println("User inserted successfully")
	return c.String(http.StatusOK, "")
}
