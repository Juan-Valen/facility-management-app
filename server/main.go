package main

import (
	"context"
	"database/sql"
	"fmt"
	"log"

	_ "github.com/jackc/pgx/v5/stdlib"
)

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
}
