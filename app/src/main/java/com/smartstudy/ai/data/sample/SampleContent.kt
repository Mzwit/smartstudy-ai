package com.smartstudy.ai.data.sample

import com.smartstudy.ai.domain.model.CardKind
import com.smartstudy.ai.domain.model.QuestionType

/**
 * A small, clearly labelled demonstration module so a new student can try revision and the
 * daily challenge before uploading their own notes (uploads arrive in Phase 2). Everything
 * here is stored with origin SAMPLE and shown with a "Sample" label, never as lecture content.
 */
object SampleContent {
    const val MODULE_CODE = "SAMPLE"
    const val MODULE_NAME = "Sample: Computing Fundamentals"

    data class Card(
        val topic: String,
        val kind: CardKind,
        val question: String,
        val answer: String,
        val keyTerms: List<String>,
        val example: String? = null,
    )

    data class Question(
        val topic: String,
        val type: QuestionType,
        val text: String,
        val marks: Int,
        val expectedAnswer: String,
        val keyTerms: List<String> = emptyList(),
        val options: List<String> = emptyList(),
        val correctOption: Int? = null,
        val language: String? = null,
    )

    val topics = listOf("Object-Oriented Programming", "Networking", "Operating Systems", "Cybersecurity", "Databases", "Programming")

    val cards = listOf(
        Card("Object-Oriented Programming", CardKind.DEFINITION, "What is polymorphism?",
            "An OOP concept that lets objects of different classes be used through a common interface, while each class implements the behaviour differently.",
            listOf("common interface", "implements the behaviour differently"),
            "Shape s = new Circle();\ns.draw();  // Circle's draw() runs"),
        Card("Object-Oriented Programming", CardKind.DEFINITION, "What is encapsulation?",
            "Keeping an object's data and the methods that use it together, and hiding the data so other code can only change it through those methods.",
            listOf("data and methods together", "hiding the data")),
        Card("Object-Oriented Programming", CardKind.DEFINITION, "What is inheritance?",
            "A class (the subclass) reuses and extends the fields and methods of another class (the superclass).",
            listOf("subclass", "superclass", "reuses")),
        Card("Networking", CardKind.DEFINITION, "What is DHCP?",
            "DHCP automatically assigns IP addresses and other network configuration (gateway, DNS) to devices on a network.",
            listOf("automatically assigns", "IP addresses", "network configuration")),
        Card("Networking", CardKind.DEFINITION, "What does DNS do?",
            "DNS translates human-readable domain names (like example.com) into the IP addresses computers use to find each other.",
            listOf("domain names", "IP addresses")),
        Card("Networking", CardKind.COMPARISON, "TCP vs UDP: what is the key difference?",
            "TCP is connection-oriented and guarantees ordered, reliable delivery. UDP is connectionless and faster, with no delivery guarantee.",
            listOf("connection-oriented", "reliable", "connectionless")),
        Card("Operating Systems", CardKind.DEFINITION, "What is a process?",
            "A process is a program currently being executed by the operating system, with its own memory space.",
            listOf("program", "being executed")),
        Card("Operating Systems", CardKind.DEFINITION, "What is a deadlock?",
            "A situation where two or more processes wait forever because each holds a resource the other needs.",
            listOf("wait forever", "holds a resource")),
        Card("Cybersecurity", CardKind.COMPARISON, "Authentication vs authorisation?",
            "Authentication checks who you are (for example a password). Authorisation decides what you are allowed to do once identified.",
            listOf("who you are", "what you are allowed to do")),
        Card("Cybersecurity", CardKind.DEFINITION, "What is phishing?",
            "A social-engineering attack that tricks people into revealing information or clicking malicious links, usually through fake messages.",
            listOf("social-engineering", "tricks", "fake messages")),
        Card("Databases", CardKind.DEFINITION, "What is a primary key?",
            "A column (or set of columns) whose value uniquely identifies each row in a table and can never be null.",
            listOf("uniquely identifies", "never be null")),
        Card("Databases", CardKind.DEFINITION, "What is normalisation?",
            "Organising tables to reduce duplicated data and avoid update anomalies, by splitting data into related tables.",
            listOf("reduce duplicated data", "anomalies")),
    )

    val questions = listOf(
        Question("Object-Oriented Programming", QuestionType.DEFINITION, "Define polymorphism.", 2,
            "Polymorphism lets objects of different classes be treated through a common interface while each implements the behaviour differently.",
            listOf("common interface", "different classes", "behaviour")),
        Question("Networking", QuestionType.DEFINITION, "Define DHCP.", 2,
            "DHCP automatically assigns IP addresses and other network configuration to devices on a network.",
            listOf("automatically", "IP address", "network configuration")),
        Question("Operating Systems", QuestionType.DEFINITION, "Define a process.", 2,
            "A program in execution, managed by the operating system with its own memory space.",
            listOf("program", "execution", "memory")),
        Question("Databases", QuestionType.DEFINITION, "Define a foreign key.", 2,
            "A column in one table that refers to the primary key of another table, linking the two tables.",
            listOf("primary key", "another table", "refers")),
        Question("Object-Oriented Programming", QuestionType.EXPLAIN, "Explain why encapsulation improves software maintainability.", 4,
            "Hiding data behind methods means internal changes do not break other code, validation happens in one place, and objects stay in a valid state.",
            listOf("hiding", "internal changes", "validation", "valid state")),
        Question("Operating Systems", QuestionType.SHORT_ANSWER, "Name the four conditions needed for a deadlock.", 4,
            "Mutual exclusion, hold and wait, no preemption and circular wait.",
            listOf("mutual exclusion", "hold and wait", "no preemption", "circular wait")),
        Question("Cybersecurity", QuestionType.COMPARE, "Compare authentication and authorisation, with one example of each.", 4,
            "Authentication verifies identity (for example logging in with a password). Authorisation decides permissions after identity is known (for example only admins can delete users).",
            listOf("verifies identity", "permissions", "password", "admin")),
        Question("Networking", QuestionType.MULTIPLE_CHOICE, "Which protocol guarantees ordered, reliable delivery?", 1,
            "TCP", options = listOf("UDP", "TCP", "ICMP", "ARP"), correctOption = 1),
        Question("Databases", QuestionType.TRUE_FALSE, "True or false: a primary key column may contain null values.", 1,
            "False", options = listOf("True", "False"), correctOption = 1),
        Question("Programming", QuestionType.PROGRAMMING, "Write a C++ program that accepts two integers and displays their sum.", 6,
            "#include <iostream>\nusing namespace std;\nint main() {\n    int a, b;\n    cin >> a >> b;\n    cout << a + b;\n    return 0;\n}",
            listOf("cin", "cout", "int", "a + b"), language = "C++"),
        Question("Programming", QuestionType.PROGRAMMING, "Write a Python function is_even(n) that returns True when n is even.", 4,
            "def is_even(n):\n    return n % 2 == 0",
            listOf("def", "%", "return"), language = "Python"),
        Question("Databases", QuestionType.SQL_QUERY, "Write an SQL query that lists the names of students older than 21 from the table students(name, age).", 3,
            "SELECT name FROM students WHERE age > 21;",
            listOf("select", "from students", "where", "age > 21"), language = "SQL"),
        Question("Programming", QuestionType.CODE_DEBUGGING, "Find the bug: for (int i = 0; i <= arr.length; i++) sum += arr[i];", 3,
            "The condition should be i < arr.length; with <= the loop reads one element past the end and throws an index out of bounds error.",
            listOf("i < arr.length", "out of bounds")),
        Question("Cybersecurity", QuestionType.SCENARIO, "A staff member receives an email asking them to 'verify' their password through a link. What should they do and why?", 4,
            "Do not click or enter the password; this is likely phishing. Report it to IT, verify through a known official channel, and delete the email.",
            listOf("phishing", "do not click", "report", "official channel")),
    )
}
