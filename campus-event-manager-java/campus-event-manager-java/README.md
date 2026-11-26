# CampusConnect (Java version)

Backend: Java (built-in web server + JDBC) + MySQL. Frontend: HTML/CSS/JavaScript (unchanged).

## One-time setup
1. Install a JDK (version 17 or newer): https://adoptium.net  -> check with:  java -version
2. Install MySQL Server + Workbench: https://dev.mysql.com/downloads/installer/
3. In Workbench: File > Open SQL Script > schema.sql, then click the lightning bolt.
   This creates the database, tables and sample data.
4. Download the MySQL driver: https://dev.mysql.com/downloads/connector/j/
   Choose "Platform Independent", unzip it, and copy the file mysql-connector-j-X.Y.Z.jar
   into the lib folder of this project.
5. Open App.java and put your MySQL password in DB_PASSWORD (near the top).

## Run (from inside this folder)
    java -cp "lib/*" App.java
Then open http://127.0.0.1:5000

## Logins
Student: favour@example.com / password123 (also amina, chidi, tola, zainab @example.com)
Admin:   admin@campus.edu / admin123  (at /admin/login)
