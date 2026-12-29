package main

import (
	"testing"
	"time"
)

func TestWorkbookChosenDays(t *testing.T) {
	s := newStore(t)
	a := add(t, s, "Aisha", 1)
	x := todaySession(t, s)
	s.AddMarks(x.ID, "P1", []Mark{{Person: a.ID, At: time.Now().UnixMilli()}})
	now := time.Now()
	month, today := now.Format("2006-01"), now.Day()
	other := today%28 + 1
	f, err := s.Workbook(month, today, other, today)
	if err != nil {
		t.Fatal(err)
	}
	col := "C"
	if today > other {
		col = "D"
	}
	if v, _ := f.GetCellValue("Global", col+"3"); v != "●" {
		t.Fatal("today should be marked, got", v)
	}
	if v, _ := f.GetCellValue("Global", "E2"); v != "" {
		t.Fatal("only two date columns expected, got", v)
	}
	if _, err := s.Workbook(month, 32); err == nil {
		t.Fatal("day 32 accepted")
	}
}
