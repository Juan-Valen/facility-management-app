package main

import (
	"context"
	"database/sql"
	"fmt"
	"log"
	"net/http"

	_ "github.com/jackc/pgx/v5/stdlib"
	"github.com/labstack/echo/v5"
	"github.com/labstack/echo/v5/middleware"
)

var db *sql.DB

func main() {
	connStr := "postgresql://appuser:4Ter-Vw*39@localhost:5432/facility_management"
	db, err := sql.Open("pgx", connStr)

	if err != nil {
		log.Fatal(err)
	}

	defer db.Close()

	if err := db.PingContext(context.Background()); err != nil {
		log.Fatal("Couldn't connect database: ", err)
	}

	fmt.Println("Successfully connected to PostgreSQL!")
	e := echo.New()

	// Middleware
	e.Use(middleware.RequestLogger())
	e.Use(middleware.Recover())

	// Route => handler
	e.GET("/", func(c *echo.Context) error {
		return c.String(http.StatusOK, "Hello, World!\n")
	})
	e.POST("/emails", emailsHandler)
	// App endpoints
	e.POST("/areas", areasHandler)
	e.POST("/products", productsHandler)
	e.POST("/spots", keysHandler)
	e.POST("/availableSpots", availableSpotsHandler)
	e.POST("/userId", userIdHandler)
	e.POST("/newUser", createUserHandler)

	if err := e.Start(":8080"); err != nil {
		e.Logger.Error("failed to start server", "error", err)
	}
}
