// USE CASE 15: Student Marks (single table `student_marks`) -> copy into src/main/java/com/example/crud/model/
package com.example.crud.model;

import com.example.crud.generic.GenericCrudController.Derived;
import com.example.crud.generic.GenericCrudController.Hidden;
import com.example.crud.generic.GenericCrudController.Range;
import com.example.crud.generic.GenericCrudController.ReadOnly;
import jakarta.persistence.*;

@Entity
@Table(name = "`student_marks`")
public class StudentMarks implements Derived {

    @Id
    @Column(name = "`usn`")
    private String usn;                       // primary key (typed by the user)

    @Column(name = "`student_name`", nullable = false)
    private String studentName;

    @Column(name = "`course_id`")
    private String courseId;

    @Column(name = "`course_name`")
    private String courseName;

    @Column(name = "`faculty_id`")
    private String facultyId;

    @Column(name = "`faculty_name`")
    private String facultyName;

    @Hidden                                   // entered by the user, NEVER shown or returned
    @Range(min = 0, max = 50)                 // CIE is out of 50
    @Column(name = "`cie_marks`", nullable = false)
    private Double cieMarks;

    @Hidden
    @Range(min = 0, max = 100)                // SEE is entered out of 100
    @Column(name = "`see_marks`", nullable = false)
    private Double seeMarks;

    @ReadOnly                                 // calculated, shown, never typed
    @Column(name = "`overall_marks`")
    private Double overallMarks;

    /** BUSINESS RULE (runs automatically on every create / update): overall = CIE (50) + SEE scaled from 100 to 50 */
    @Override
    public void calculate() {
        if (cieMarks == null || seeMarks == null) {
            overallMarks = null;
            return;
        }
        overallMarks = Math.round((cieMarks + seeMarks * 50.0 / 100.0) * 100.0) / 100.0;
    }
}

src/main/java/com/example/crud/model/LibraryBorrow.java

//API
//GET ALL - http://localhost:8080/api/StudentMarks
//GET - http://localhost:8080/api/StudentMarks/1MS23CS000
// POST - http://localhost:8080/api/StudentMarks
{
    "usn": "1MS23CS000",
    "studentName": "NAME",
    "courseId": "CS501",
    "courseName": "Machine Learning",
    "facultyId": "F101",
    "facultyName": "Dr Kumar",
    "cieMarks": 40,
    "seeMarks": 80
}
//PUT - http://localhost:8080/api/StudentMarks/1MS23CS000
{
    "cieMarks": 45,
    "seeMarks": 90
}
// DELETE - http://localhost:8080/api/StudentMarks/1MS23CS000
// DELETE ALL - http://localhost:8080/api/StudentMarks/all?confirm=true