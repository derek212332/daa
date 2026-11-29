// USE CASE 16: Library book borrowing / returning (ONE table `library_borrow`) -> copy into src/main/java/com/example/crud/model/
package com.example.crud.model;

import com.example.crud.generic.GenericCrudController.Derived;
import com.example.crud.generic.GenericCrudController.ReadOnly;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "`library_borrow`")
public class LibraryBorrow implements Derived {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)     // delete this line if borrow_id is not auto_increment
    @Column(name = "`borrow_id`")
    private Integer borrowId;

    @Column(name = "`student_usn`", nullable = false)
    private String studentUsn;

    @Column(name = "`student_name`")
    private String studentName;

    @Column(name = "`book_id`", nullable = false)
    private String bookId;

    @Column(name = "`book_title`")
    private String bookTitle;

    @Column(name = "`issue_date`", nullable = false)
    private LocalDate issueDate;

    @Column(name = "`due_date`")
    private LocalDate dueDate;

    @Column(name = "`return_date`")                          // empty = still borrowed.  RETURN A BOOK = update the record, set return_date
    private LocalDate returnDate;

    @ReadOnly @Column(name = "`status`")                     // ISSUED / OVERDUE / RETURNED  (calculated)
    private String status;

    @ReadOnly @Column(name = "`fine`")                       // Rs 2 per late day            (calculated)
    private Double fine;

    /** BUSINESS RULES, run automatically on every create / update (single, selected, all) */
    @Override
    public void calculate() {
        if (dueDate == null && issueDate != null) dueDate = issueDate.plusDays(14);       // default loan period: 14 days
        LocalDate end = (returnDate != null) ? returnDate : LocalDate.now();
        long lateDays = (dueDate == null) ? 0 : Math.max(0, ChronoUnit.DAYS.between(dueDate, end));
        fine = lateDays * 2.0;
        status = (returnDate != null) ? "RETURNED" : (lateDays > 0 ? "OVERDUE" : "ISSUED");
    }
}

//api
//get all - http://localhost:8080/api/LibraryBorrow
//get - http://localhost:8080/api/LibraryBorrow/1
//get name - http://localhost:8080/api/LibraryBorrow/search?q=name
// GET usn-  http://localhost:8080/api/LibraryBorrow/search?q=1MS23CS000&field=studentUsn
//post - http://localhost:8080/api/LibraryBorrow
{
  "studentUsn": "1MS23CS00",
  "studentName": "ANME",
  "bookId": "B101",
  "bookTitle": "Java Programming",
  "issueDate": "2026-11-27",
  "dueDate": "2026-12-10",
  "returnDate": null
}
//PUT http://localhost:8080/api/LibraryBorrow/1
{
  "dueDate": "2026-12-15",
  "returnDate": "2026-12-05"
}
//DELETE -  http://localhost:8080/api/LibraryBorrow/1
//DELETE ALL - http://localhost:8080/api/LibraryBorrow/all?confirm=true