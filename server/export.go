package main

import (
	"errors"
	"fmt"
	"net/http"
	"slices"
	"time"

	"github.com/xuri/excelize/v2"
)

type sheetRow struct {
	Name string `json:"name"`
	Days []int  `json:"days"`
}

func (r *sheetRow) has(d int) bool { return slices.Contains(r.Days, d) }

// month gathers who was present on which day, split into the two pages.
func (s *Store) month(month string) (map[string][]*sheetRow, time.Time, error) {
	t, err := time.Parse("2006-01", month)
	if err != nil {
		return nil, t, errors.New("the month is not valid")
	}
	pages := map[string][]*sheetRow{}
	byID := map[string]*sheetRow{}
	rows, err := s.db.Query(`SELECT id,name,status FROM people p WHERE deleted=0 OR EXISTS(SELECT 1 FROM presence x JOIN sessions s ON s.id=x.session_id WHERE x.person_id=p.id AND x.present=1 AND s.deleted=0 AND s.date LIKE ?) ORDER BY name COLLATE NOCASE`, month+"-%")
	if err != nil {
		return nil, t, err
	}
	for rows.Next() {
		var id, status string
		r := &sheetRow{Days: []int{}}
		rows.Scan(&id, &r.Name, &status)
		byID[id] = r
		pages[status] = append(pages[status], r)
	}
	rows.Close()
	rows, err = s.db.Query(`SELECT DISTINCT x.person_id,s.date FROM presence x JOIN sessions s ON s.id=x.session_id WHERE x.present=1 AND s.deleted=0 AND s.date LIKE ? ORDER BY s.date`, month+"-%")
	if err != nil {
		return nil, t, err
	}
	defer rows.Close()
	for rows.Next() {
		var id, date string
		rows.Scan(&id, &date)
		if d, err := time.Parse("2006-01-02", date); err == nil && byID[id] != nil {
			byID[id].Days = append(byID[id].Days, d.Day())
		}
	}
	return pages, t, rows.Err()
}

// Workbook builds the month's file: page 1 "Regular", page 2 "New".
func (s *Store) Workbook(month string) (*excelize.File, error) {
	pages, t, err := s.month(month)
	if err != nil {
		return nil, err
	}
	f := excelize.NewFile()
	f.SetSheetName("Sheet1", "Regular")
	f.NewSheet("New")
	line := []excelize.Border{}
	for _, side := range []string{"left", "right", "top", "bottom"} {
		line = append(line, excelize.Border{Type: side, Color: "D9D9DE", Style: 1})
	}
	style := func(bold, center, fill bool, num string) int {
		st := &excelize.Style{Border: line, Font: &excelize.Font{Family: "Arial", Size: 10, Bold: bold}, Alignment: &excelize.Alignment{Vertical: "center", Indent: 1}}
		if center {
			st.Alignment = &excelize.Alignment{Vertical: "center", Horizontal: "center"}
		}
		if fill {
			st.Fill = excelize.Fill{Type: "pattern", Pattern: 1, Color: []string{"EEF1F6"}}
		}
		if num != "" {
			st.CustomNumFmt = &num
		}
		id, _ := f.NewStyle(st)
		return id
	}
	title, _ := f.NewStyle(&excelize.Style{Font: &excelize.Font{Family: "Arial", Size: 16, Bold: true}, Alignment: &excelize.Alignment{Vertical: "center", Indent: 1}})
	hName, hDay, name, dot, total := style(true, false, true, ""), style(true, true, true, ""), style(false, false, false, ""), style(false, true, false, ""), style(true, true, true, "0;;")
	days := t.AddDate(0, 1, -1).Day()
	cell := func(c, r int) string { x, _ := excelize.CoordinatesToCellName(c, r); return x }
	for sheet, status := range map[string]string{"Regular": "regular", "New": "new"} {
		list := pages[status]
		n := max(len(list), 1)
		last := 2 + n
		f.SetCellValue(sheet, "A1", t.Format("January 2006"))
		f.SetCellStyle(sheet, "A1", "A1", title)
		f.SetRowHeight(sheet, 1, 34)
		f.SetCellValue(sheet, "A2", "Name")
		f.SetCellStyle(sheet, "A2", "A2", hName)
		f.SetCellStyle(sheet, "A3", cell(1, last), name)
		f.SetCellStyle(sheet, "B2", cell(days+1, 2), hDay)
		f.SetCellStyle(sheet, "B3", cell(days+1, last), dot)
		f.SetCellStyle(sheet, cell(1, last+1), cell(1, last+1), hName)
		f.SetCellStyle(sheet, cell(2, last+1), cell(days+1, last+1), total)
		for i, r := range list {
			f.SetCellStr(sheet, cell(1, 3+i), r.Name)
		}
		for d := 1; d <= days; d++ {
			f.SetCellValue(sheet, cell(d+1, 2), d)
			c := 0
			for i, r := range list {
				if r.has(d) {
					f.SetCellStr(sheet, cell(d+1, 3+i), "●")
					c++
				}
			}
			// Value first so viewers that do not calculate still show the count.
			f.SetCellValue(sheet, cell(d+1, last+1), c)
			f.SetCellFormula(sheet, cell(d+1, last+1), fmt.Sprintf(`COUNTIF(%s:%s,"●")`, cell(d+1, 3), cell(d+1, last)))
		}
		for r := 2; r <= last+1; r++ {
			f.SetRowHeight(sheet, r, 20)
		}
		f.SetColWidth(sheet, "A", "A", 26)
		lastCol, _ := excelize.ColumnNumberToName(days + 1)
		f.SetColWidth(sheet, "B", lastCol, 4.3)
		no, yes, one, zero, land, a4 := false, true, 1, 0, "landscape", 9
		f.SetSheetView(sheet, 0, &excelize.ViewOptions{ShowGridLines: &no})
		f.SetPanes(sheet, &excelize.Panes{Freeze: true, XSplit: 1, YSplit: 2, TopLeftCell: "B3", ActivePane: "bottomRight"})
		f.SetSheetProps(sheet, &excelize.SheetPropsOptions{FitToPage: &yes})
		f.SetPageLayout(sheet, &excelize.PageLayoutOptions{Orientation: &land, Size: &a4, FitToWidth: &one, FitToHeight: &zero})
	}
	f.SetActiveSheet(0)
	return f, nil
}

// hMonth is the month's sheet as data, for a phone or tablet to show.
func (s *Server) hMonth(w http.ResponseWriter, r *http.Request) {
	pages, _, err := s.st.month(r.URL.Query().Get("month"))
	if err != nil {
		fail(w, 400, err)
		return
	}
	out := map[string][]sheetRow{"regular": {}, "new": {}}
	for k, l := range pages {
		for _, x := range l {
			out[k] = append(out[k], *x)
		}
	}
	reply(w, 200, out)
}

func (s *Server) export(w http.ResponseWriter, r *http.Request) {
	month := r.URL.Query().Get("month")
	f, err := s.st.Workbook(month)
	if err != nil {
		fail(w, 400, err)
		return
	}
	defer f.Close()
	w.Header().Set("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
	w.Header().Set("Content-Disposition", `attachment; filename="Attendance `+month+`.xlsx"`)
	f.Write(w)
}
