package main

import (
	"context"
	"database/sql"
	"fmt"
	"log"
	"net/http"
	"os"

	_ "github.com/jackc/pgx/v5/stdlib"
	"github.com/labstack/echo/v5"
)

var Db *sql.DB

func main() {
	Cfg = loadConfig()
	if len(os.Args) > 1 && os.Args[1] == "-healthcheck" {
		os.Exit(runHealthcheck(Cfg.Port))
	}

	// Assign the package-level Db (":=" here would shadow it and leave Db nil in the handlers).
	var err error
	Db, err = sql.Open("pgx", Cfg.DatabaseURL)
	if err != nil {
		log.Fatal(err)
	}
	defer Db.Close()

	if err := Db.PingContext(context.Background()); err != nil {
		log.Fatal("Couldn't connect database: ", err)
	}

	fmt.Println("Successfully connected to PostgreSQL!")
	e := newServer()
	pusher = newFCMFromEnv() // nil unless FCM_PROJECT_ID + FCM_CREDENTIALS_FILE are set
	jobs, stopJobs := context.WithCancel(context.Background())
	defer stopJobs()
	startJobs(jobs)

	if err := e.Start(":" + Cfg.Port); err != nil {
		e.Logger.Error("failed to start server", "error", err)
	}
}

// newServer wires Juan's original routes and the app API under /api.
func newServer() *echo.Echo {
	e := echo.New()
	installGlobalMiddleware(e)

	// Route => handler
	e.GET("/", func(c *echo.Context) error {
		return c.String(http.StatusOK, "Hello, World!\n")
	})
	// Juan's original endpoints (kept as they are; protected like the rest).
	legacy := e.Group("", authMiddleware())
	legacy.POST("/emails", emailsHandler)
	legacy.POST("/areas", areasHandler)
	legacy.POST("/products", productsHandler)
	legacy.POST("/spots", keysHandler)
	legacy.POST("/availableSpots", availableSpotsHandler)
	legacy.POST("/userId", userIdHandler)
	legacy.POST("/newUser", createUserHandler)

	registerAPI(e)
	return e
}
