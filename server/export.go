package main

import (
	"errors"
	"fmt"
	"maps"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/xuri/excelize/v2"
)

type sheetRow struct {
	ID   string `json:"id"` // shown number, such as AT-00001
	Name string `json:"name"`
	Days []int  `json:"days"`
	Late []int  `json:"late,omitempty"` // days counted after the session was opened again
}

func (r *sheetRow) has(d int) bool { return slices.Contains(r.Days, d) }

type roomPage struct {
	Name string      `json:"name"`
	Rows []*sheetRow `json:"rows"`
}

// sheets is a month as it is written out: everyone by status, then one page per
// room with those first seen there on each day.
type sheets struct {
	regular, fresh []*sheetRow
	rooms          []roomPage
}

// month gathers who was present on which day.
func (s *Store) month(month string) (sheets, time.Time, error) {
	var out sheets
	t, err := time.Parse("2006-01", month)
	if err != nil {
		return out, t, errors.New("the month is not valid")
	}
	byID := map[string]*sheetRow{}
	order := []string{} // by name
	rows, err := s.db.Query(`SELECT id,name,status,IFNULL((SELECT MIN(n) FROM numbers WHERE person_id=p.id AND old=0),0) FROM people p WHERE deleted=0 OR EXISTS(SELECT 1 FROM presence x JOIN sessions s ON s.id=x.session_id WHERE x.person_id=p.id AND x.present=1 AND s.deleted=0 AND s.date LIKE ?) ORDER BY name COLLATE NOCASE`, month+"-%")
	if err != nil {
		return out, t, err
	}
	for rows.Next() {
		var id, status string
		r := &sheetRow{Days: []int{}}
		var n int64
		rows.Scan(&id, &r.Name, &status, &n)
		r.ID = showNumber(n)
		byID[id] = r
		order = append(order, id)
		if status == "new" {
			out.fresh = append(out.fresh, r)
		} else {
			out.regular = append(out.regular, r)
		}
	}
	rows.Close()
	// The first room that saw someone on a day gets that day. A mark made by hand has no room.
	rows, err = s.db.Query(`SELECT x.person_id,s.date,x.room,x.late FROM presence x JOIN sessions s ON s.id=x.session_id WHERE x.present=1 AND s.deleted=0 AND s.date LIKE ? ORDER BY s.date,x.late,x.room='',x.seen_at`, month+"-%")
	if err != nil {
		return out, t, err
	}
	defer rows.Close()
	there := map[string]map[string][]int{} // room, person, days
	spelled := map[string]string{}
	last := ""
	seen := map[string]bool{}
	for rows.Next() {
		var id, date, room string
		var late bool
		rows.Scan(&id, &date, &room, &late)
		d, err := time.Parse("2006-01-02", date)
		if err != nil || byID[id] == nil {
			continue
		}
		if date != last {
			last, seen = date, map[string]bool{}
		}
		if seen[id] {
			continue
		}
		seen[id] = true
		byID[id].Days = append(byID[id].Days, d.Day())
		if late {
			byID[id].Late = append(byID[id].Late, d.Day())
		}
		if room == "" {
			continue
		}
		k := strings.ToLower(room)
		if there[k] == nil {
			there[k], spelled[k] = map[string][]int{}, room
		}
		there[k][id] = append(there[k][id], d.Day())
	}
	if err := rows.Err(); err != nil {
		return out, t, err
	}
	rows.Close()
	listed, _, err := s.Rooms()
	if err != nil {
		return out, t, err
	}
	names := []string{}
	for _, r := range listed {
		names = append(names, r.Name)
		delete(spelled, strings.ToLower(r.Name))
	}
	// Rooms since deleted, or typed on a phone before there was a list.
	gone := slices.Collect(maps.Values(spelled))
	slices.Sort(gone)
	for _, name := range append(names, gone...) {
		p := roomPage{Name: name, Rows: []*sheetRow{}}
		for _, id := range order {
			if days := there[strings.ToLower(name)][id]; days != nil {
				p.Rows = append(p.Rows, &sheetRow{ID: byID[id].ID, Name: byID[id].Name, Days: days, Late: byID[id].Late})
			}
		}
		out.rooms = append(out.rooms, p)
	}
	return out, t, nil
}

// sheetName is the saved file's name, without the ending.
func sheetName(month string, chosen bool) string {
	if chosen {
		return "Attendance " + month + " chosen days"
	}
	return "Attendance " + month
}

// pageName makes a room's name fit for an Excel page that is not in used yet.
func pageName(name string, used map[string]bool) string {
	clean := strings.Trim(strings.Map(func(r rune) rune {
		if strings.ContainsRune(`[]:*?/\`, r) {
			return '-'
		}
		return r
	}, name), "' ")
	if clean == "" {
		clean = "Room"
	}
	for i := 1; ; i++ {
		n, end := []rune(clean), ""
		if i > 1 {
			end = fmt.Sprintf(" (%d)", i)
		}
		if room := 31 - len(end); len(n) > room {
			n = n[:room]
		}
		p := strings.TrimRight(string(n), "' ") + end
		if !used[strings.ToLower(p)] {
			used[strings.ToLower(p)] = true
			return p
		}
	}
}

// Workbook builds the month's file: "Global" for Regular people, "New", then a page per room.
// With chosen days only those dates get a column, and a room's page lists who was there on them.
func (s *Store) Workbook(month string, chosen ...int) (*excelize.File, error) {
	m, t, err := s.month(month)
	if err != nil {
		return nil, err
	}
	length := t.AddDate(0, 1, -1).Day()
	dates := slices.Clone(chosen)
	slices.Sort(dates)
	dates = slices.Compact(dates)
	if len(dates) > 0 && (dates[0] < 1 || dates[len(dates)-1] > length) {
		return nil, errors.New("the chosen days are not valid")
	}
	if len(dates) == 0 {
		for d := 1; d <= length; d++ {
			dates = append(dates, d)
		}
	} else {
		for i := range m.rooms {
			m.rooms[i].Rows = slices.DeleteFunc(m.rooms[i].Rows, func(r *sheetRow) bool { return !slices.ContainsFunc(dates, r.has) })
		}
	}
	f := excelize.NewFile()
	f.SetSheetName("Sheet1", "Global")
	f.NewSheet("New")
	type page struct {
		sheet string
		list  []*sheetRow
	}
	all := []page{{"Global", m.regular}, {"New", m.fresh}}
	used := map[string]bool{"global": true, "new": true, "history": true}
	for _, r := range m.rooms {
		name := pageName(r.Name, used)
		if _, err := f.NewSheet(name); err != nil {
			return nil, err
		}
		all = append(all, page{name, r.Rows})
	}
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
	// Counted after the session was opened again: the same dot in orange, still in the count.
	orange := style(false, true, false, "")
	if st, err := f.GetStyle(orange); err == nil {
		st.Font.Color = "F2801F"
		orange, _ = f.NewStyle(st)
	}
	days := len(dates) // date columns
	cell := func(c, r int) string { x, _ := excelize.CoordinatesToCellName(c, r); return x }
	for _, p := range all {
		sheet, list := p.sheet, p.list
		n := max(len(list), 1)
		last := 2 + n
		f.SetCellValue(sheet, "A1", t.Format("January 2006"))
		f.SetCellStyle(sheet, "A1", "A1", title)
		f.SetRowHeight(sheet, 1, 34)
		f.SetCellValue(sheet, "A2", "ID")
		f.SetCellValue(sheet, "B2", "Name")
		f.SetCellStyle(sheet, "A2", "B2", hName)
		f.SetCellStyle(sheet, "A3", cell(2, last), name)
		f.SetCellStyle(sheet, "C2", cell(days+2, 2), hDay)
		f.SetCellStyle(sheet, "C3", cell(days+2, last), dot)
		f.SetCellStyle(sheet, cell(1, last+1), cell(2, last+1), hName)
		f.SetCellStyle(sheet, cell(3, last+1), cell(days+2, last+1), total)
		for i, r := range list {
			f.SetCellStr(sheet, cell(1, 3+i), r.ID)
			f.SetCellStr(sheet, cell(2, 3+i), r.Name)
		}
		for col, d := range dates {
			x := col + 3
			f.SetCellValue(sheet, cell(x, 2), d)
			c := 0
			for i, r := range list {
				if r.has(d) {
					f.SetCellStr(sheet, cell(x, 3+i), "●")
					if slices.Contains(r.Late, d) {
						f.SetCellStyle(sheet, cell(x, 3+i), cell(x, 3+i), orange)
					}
					c++
				}
			}
			// Value first so viewers that do not calculate still show the count.
			f.SetCellValue(sheet, cell(x, last+1), c)
			f.SetCellFormula(sheet, cell(x, last+1), fmt.Sprintf(`COUNTIF(%s:%s,"●")`, cell(x, 3), cell(x, last)))
		}
		for r := 2; r <= last+1; r++ {
			f.SetRowHeight(sheet, r, 20)
		}
		f.SetColWidth(sheet, "A", "A", 11)
		f.SetColWidth(sheet, "B", "B", 26)
		lastCol, _ := excelize.ColumnNumberToName(days + 2)
		f.SetColWidth(sheet, "C", lastCol, 4.3)
		no, yes, one, zero, land, a4 := false, true, 1, 0, "landscape", 9
		f.SetSheetView(sheet, 0, &excelize.ViewOptions{ShowGridLines: &no})
		f.SetPanes(sheet, &excelize.Panes{Freeze: true, XSplit: 2, YSplit: 2, TopLeftCell: "C3", ActivePane: "bottomRight"})
		f.SetSheetProps(sheet, &excelize.SheetPropsOptions{FitToPage: &yes})
		f.SetPageLayout(sheet, &excelize.PageLayoutOptions{Orientation: &land, Size: &a4, FitToWidth: &one, FitToHeight: &zero})
	}
	f.SetActiveSheet(0)
	return f, nil
}

// hMonth is the month's sheet as data, for a phone or tablet to show.
func (s *Server) hMonth(w http.ResponseWriter, r *http.Request) {
	m, _, err := s.st.month(r.URL.Query().Get("month"))
	if err != nil {
		fail(w, 400, err)
		return
	}
	list := func(l []*sheetRow) []*sheetRow { return append([]*sheetRow{}, l...) }
	rooms := append([]roomPage{}, m.rooms...)
	reply(w, 200, map[string]any{"regular": list(m.regular), "new": list(m.fresh), "rooms": rooms})
}

func (s *Server) export(w http.ResponseWriter, r *http.Request) {
	month := r.URL.Query().Get("month")
	var days []int
	if list := r.URL.Query().Get("days"); list != "" {
		for _, x := range strings.Split(list, ",") {
			d, err := strconv.Atoi(x)
			if err != nil {
				fail(w, 400, errors.New("the chosen days are not valid"))
				return
			}
			days = append(days, d)
		}
	}
	f, err := s.st.Workbook(month, days...)
	if err != nil {
		fail(w, 400, err)
		return
	}
	defer f.Close()
	w.Header().Set("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
	w.Header().Set("Content-Disposition", `attachment; filename="`+sheetName(month, len(days) > 0)+`.xlsx"`)
	f.Write(w)
}
