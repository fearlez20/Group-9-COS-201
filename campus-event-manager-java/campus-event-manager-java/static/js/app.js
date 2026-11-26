// app.js - the JavaScript for every page.
// The same file is loaded on all pages. At the bottom, we look at
// <body data-page="..."> to decide which page-specific code to run.

// ---------------------------------------------------------------
// PART 1: Small helper functions used by all pages
// ---------------------------------------------------------------

// Talk to the Python backend. "fetch" sends a request to a URL and waits for the answer.
// "async/await" lets us write "wait for the answer" in a simple top-to-bottom way.
async function api(url, method = "GET", body = null) {
  const options = { method: method, headers: { "Content-Type": "application/json" } };
  if (body) {
    options.body = JSON.stringify(body);   // turn a JS object into JSON text
  }
  const response = await fetch(url, options);
  const data = await response.json();      // turn the JSON text from Python back into an object
  if (!response.ok) {
    throw new Error(data.error || "Something went wrong.");  // jump to the catch block
  }
  return data;
}

// Make text safe to put inside HTML (stops people from injecting HTML/scripts).
function esc(text) {
  const div = document.createElement("div");
  div.textContent = text == null ? "" : text;
  return div.innerHTML;
}

// "2026-10-11" -> "11 Oct 2026"
function formatDate(dateString) {
  const d = new Date(dateString + "T00:00:00");
  return d.toLocaleDateString("en-GB", { day: "numeric", month: "short", year: "numeric" });
}

// "14:00" -> "2:00 PM"
function formatTime(timeString) {
  const parts = timeString.split(":");
  const hour = Number(parts[0]);
  const suffix = hour >= 12 ? "PM" : "AM";
  return (hour % 12 || 12) + ":" + parts[1] + " " + suffix;
}

// Today as "YYYY-MM-DD", in the same format as the dates in events.json.
function todayString() {
  const now = new Date();
  const month = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return now.getFullYear() + "-" + month + "-" + day;
}

// Show a green (success) or red (error) message in the box with the given id.
function showMessage(type, text, boxId = "message") {
  const box = document.getElementById(boxId);
  box.textContent = text;
  box.className = "message " + type;   // "message error" or "message success"
}

function hideMessage(boxId = "message") {
  document.getElementById(boxId).className = "message hidden";
}

// Shortcut: document.getElementById("x") -> $("x")
function $(id) {
  return document.getElementById(id);
}

// ---------------------------------------------------------------
// PART 2: Who is logged in? Build the navigation bar.
// ---------------------------------------------------------------

let currentUser = null;   // stays null if nobody is logged in
let categories = [];

async function loadSession() {
  const data = await api("/api/me");
  currentUser = data.user;
  categories = data.categories;
  buildNavbar();
}

function buildNavbar() {
  let links = '<a href="/">Events</a>';
  if (currentUser && currentUser.role === "student") {
    links += '<a href="/dashboard">My dashboard</a>';
    links += '<button class="link-btn" id="logout-btn">Logout (' + esc(currentUser.name.split(" ")[0]) + ")</button>";
  } else if (currentUser && currentUser.role === "admin") {
    links += '<a href="/admin">Admin dashboard</a>';
    links += '<button class="link-btn" id="logout-btn">Logout</button>';
  } else {
    links += '<a href="/login">Login</a>';
    links += '<a href="/register" class="nav-cta">Register</a>';
  }

  $("navbar").className = "navbar";
  $("navbar").innerHTML =
    '<div class="nav-inner">' +
      '<a href="/" class="logo">Campus<span>Connect</span></a>' +
      '<button class="menu-toggle" id="menu-toggle">Menu</button>' +
      '<nav class="nav-links" id="nav-links">' + links + "</nav>" +
    "</div>";

  $("menu-toggle").addEventListener("click", function () {
    $("nav-links").classList.toggle("open");
  });

  if ($("logout-btn")) {
    $("logout-btn").addEventListener("click", async function () {
      await api("/api/logout", "POST");
      window.location.href = "/";
    });
  }
}

// ---------------------------------------------------------------
// PART 3: Homepage - event cards, search and filters
// ---------------------------------------------------------------

function eventCardHtml(event) {
  const isPast = event.date < todayString();
  return (
    '<div class="card">' +
      '<span class="badge ' + esc(event.category) + '">' + esc(event.category) + "</span>" +
      "<h3>" + esc(event.title) + "</h3>" +
      '<div class="meta">' + formatDate(event.date) + " at " + formatTime(event.time) + "<br>" + esc(event.location) + "</div>" +
      '<div class="desc">' + esc(event.description.length > 100 ? event.description.slice(0, 100) + "..." : event.description) + "</div>" +
      '<div class="card-footer">' +
        '<span class="attending">' + event.attendees + " attending" + (isPast ? " &middot; past event" : "") + "</span>" +
        '<a class="btn btn-primary btn-small" href="/event/' + event.id + '">View event</a>' +
      "</div>" +
    "</div>"
  );
}

async function loadEvents() {
  // Build the URL, e.g. /api/events?q=tech&category=Career&upcoming=1
  const params = new URLSearchParams();
  params.set("q", $("search-input").value.trim());
  params.set("category", $("filter-category").value);
  params.set("date", $("filter-date").value);
  if ($("filter-upcoming").checked) {
    params.set("upcoming", "1");
  }

  const events = await api("/api/events?" + params.toString());

  $("events-grid").innerHTML = events.map(eventCardHtml).join("");
  $("empty-state").classList.toggle("hidden", events.length > 0);
  $("results-title").textContent = events.length + (events.length === 1 ? " event found" : " events found");

  // Highlight the chip that matches the selected category
  document.querySelectorAll(".chip").forEach(function (chip) {
    chip.classList.toggle("active", chip.dataset.category === $("filter-category").value);
  });
}

async function initHome() {
  // Fill the category dropdown and the category chips from the list Python gave us
  categories.forEach(function (name) {
    $("filter-category").innerHTML += '<option value="' + name + '">' + name + "</option>";
    $("category-chips").innerHTML += '<button class="chip" data-category="' + name + '">' + name + "</button>";
  });

  // Clicking a chip picks that category (clicking it again clears it)
  $("category-chips").addEventListener("click", function (e) {
    if (e.target.classList.contains("chip")) {
      const picked = e.target.dataset.category;
      $("filter-category").value = $("filter-category").value === picked ? "" : picked;
      loadEvents();
    }
  });

  $("search-form").addEventListener("submit", function (e) {
    e.preventDefault();   // stop the page from reloading
    loadEvents();
  });
  $("filter-category").addEventListener("change", loadEvents);
  $("filter-date").addEventListener("change", loadEvents);
  $("filter-upcoming").addEventListener("change", loadEvents);
  $("clear-filters").addEventListener("click", function () {
    $("search-input").value = "";
    $("filter-category").value = "";
    $("filter-date").value = "";
    $("filter-upcoming").checked = true;
    loadEvents();
  });

  loadEvents();
}

// ---------------------------------------------------------------
// PART 4: Login, register and admin login forms
// ---------------------------------------------------------------

function initLogin() {
  $("login-form").addEventListener("submit", async function (e) {
    e.preventDefault();
    try {
      await api("/api/login", "POST", { email: $("email").value, password: $("password").value });
      window.location.href = "/dashboard";
    } catch (error) {
      showMessage("error", error.message);
    }
  });
}

function initRegister() {
  $("register-form").addEventListener("submit", async function (e) {
    e.preventDefault();
    try {
      await api("/api/register", "POST", {
        name: $("name").value,
        email: $("email").value,
        student_id: $("student_id").value,
        password: $("password").value,
      });
      window.location.href = "/dashboard";
    } catch (error) {
      showMessage("error", error.message);
    }
  });
}

function initAdminLogin() {
  $("admin-login-form").addEventListener("submit", async function (e) {
    e.preventDefault();
    try {
      await api("/api/admin/login", "POST", { email: $("email").value, password: $("password").value });
      window.location.href = "/admin";
    } catch (error) {
      showMessage("error", error.message);
    }
  });
}

// ---------------------------------------------------------------
// PART 5: Event details page and RSVP button
// ---------------------------------------------------------------

async function initEventPage() {
  // The URL looks like /event/3 - the last piece is the event id.
  const eventId = window.location.pathname.split("/").pop();
  await showEvent(eventId);
}

async function showEvent(eventId) {
  let data;
  try {
    data = await api("/api/events/" + eventId);
  } catch (error) {
    $("event-details").innerHTML = '<div class="empty"><h3>Event not found</h3><a href="/" class="btn btn-primary">Back to events</a></div>';
    return;
  }

  const event = data.event;
  const isPast = event.date < todayString();
  const isFull = event.max_attendees && event.attendees >= event.max_attendees;

  // Decide which RSVP buttons to show
  let rsvpHtml = "";
  if (!currentUser) {
    rsvpHtml = '<a href="/login" class="btn btn-primary">Log in to RSVP</a>';
  } else if (currentUser.role === "admin") {
    rsvpHtml = '<span class="muted">You are logged in as admin. Students RSVP from their own accounts.</span>';
  } else if (data.has_rsvp) {
    rsvpHtml = '<button class="btn btn-success" disabled>&#10003; RSVP CONFIRMED</button>' +
               '<button class="btn btn-danger" id="cancel-rsvp-btn">Cancel RSVP</button>';
  } else if (isPast) {
    rsvpHtml = '<span class="muted">This event has already happened.</span>';
  } else if (isFull) {
    rsvpHtml = '<button class="btn btn-light" disabled>Event full</button>';
  } else {
    rsvpHtml = '<button class="btn btn-primary" id="rsvp-btn">RSVP TO EVENT</button>';
  }

  const capacity = event.max_attendees ? " of " + event.max_attendees : "";

  $("event-details").innerHTML =
    '<span class="badge ' + esc(event.category) + '">' + esc(event.category) + "</span>" +
    '<h1 class="detail-title">' + esc(event.title) + "</h1>" +
    '<ul class="detail-list">' +
      "<li><span>Date</span><strong>" + formatDate(event.date) + "</strong></li>" +
      "<li><span>Time</span><strong>" + formatTime(event.time) + "</strong></li>" +
      "<li><span>Location</span><strong>" + esc(event.location) + "</strong></li>" +
      "<li><span>Organizer</span><strong>" + esc(event.organizer) + "</strong></li>" +
      "<li><span>Attendees</span><strong>" + event.attendees + capacity + "</strong></li>" +
    "</ul>" +
    "<h3>About this event</h3>" +
    "<p>" + esc(event.description) + "</p>" +
    '<div class="rsvp-row">' + rsvpHtml + "</div>";

  if ($("rsvp-btn")) {
    $("rsvp-btn").addEventListener("click", async function () {
      try {
        await api("/api/events/" + eventId + "/rsvp", "POST");
        await showEvent(eventId);                      // reload to show the new button + count
        showMessage("success", "You're in! Your RSVP is confirmed.");
      } catch (error) {
        showMessage("error", error.message);
      }
    });
  }
  if ($("cancel-rsvp-btn")) {
    $("cancel-rsvp-btn").addEventListener("click", async function () {
      try {
        await api("/api/events/" + eventId + "/rsvp", "DELETE");
        await showEvent(eventId);
        showMessage("success", "Your RSVP has been cancelled.");
      } catch (error) {
        showMessage("error", error.message);
      }
    });
  }
}

// ---------------------------------------------------------------
// PART 6: Student dashboard
// ---------------------------------------------------------------

async function loadStudentDashboard() {
  let data;
  try {
    data = await api("/api/dashboard");
  } catch (error) {
    window.location.href = "/login";    // not logged in
    return;
  }

  $("welcome").textContent = "Welcome, " + data.user.name.split(" ")[0] + " \uD83D\uDC4B";
  $("stat-available").textContent = data.events_available;
  $("stat-rsvps").textContent = data.my_rsvps;
  $("stat-upcoming").textContent = data.upcoming;

  $("empty-state").classList.toggle("hidden", data.my_events.length > 0);
  $("my-events").innerHTML = data.my_events.map(function (event) {
    const isPast = event.date < todayString();
    return (
      '<div class="list-item">' +
        "<div>" +
          "<h3>" + esc(event.title) + "</h3>" +
          '<div class="muted">' + formatDate(event.date) + " at " + formatTime(event.time) + " &middot; " + esc(event.location) + "</div>" +
          '<span class="badge ' + (isPast ? "past" : "confirmed") + '">' + (isPast ? "Past event" : "RSVP confirmed") + "</span>" +
        "</div>" +
        '<div class="item-actions">' +
          '<a class="btn btn-light btn-small" href="/event/' + event.id + '">View event</a>' +
          '<button class="btn btn-danger btn-small" data-cancel="' + event.id + '">Cancel RSVP</button>' +
        "</div>" +
      "</div>"
    );
  }).join("");
}

function initStudentDashboard() {
  // One click listener for all "Cancel RSVP" buttons (they are created by JavaScript).
  $("my-events").addEventListener("click", async function (e) {
    const eventId = e.target.dataset.cancel;
    if (!eventId) return;
    try {
      await api("/api/events/" + eventId + "/rsvp", "DELETE");
      await loadStudentDashboard();
      showMessage("success", "RSVP cancelled.");
    } catch (error) {
      showMessage("error", error.message);
    }
  });
  loadStudentDashboard();
}

// ---------------------------------------------------------------
// PART 7: Admin dashboard
// ---------------------------------------------------------------

let adminEvents = [];        // the list of all events (kept so Edit can fill the form)
let editingEventId = null;   // null = creating a new event, a number = editing that event

async function loadAdminDashboard() {
  if (!currentUser || currentUser.role !== "admin") {
    window.location.href = "/admin/login";
    return;
  }

  const stats = await api("/api/admin/stats");
  $("stat-events").textContent = stats.total_events;
  $("stat-students").textContent = stats.total_students;
  $("stat-rsvps").textContent = stats.total_rsvps;
  $("stat-upcoming").textContent = stats.upcoming_events;

  adminEvents = await api("/api/events");
  $("events-table").innerHTML = adminEvents.map(function (event) {
    return (
      "<tr>" +
        "<td><strong>" + esc(event.title) + '</strong><br><span class="muted">' + esc(event.category) + "</span></td>" +
        "<td>" + formatDate(event.date) + "</td>" +
        "<td>" + event.attendees + (event.max_attendees ? " / " + event.max_attendees : "") + "</td>" +
        '<td><div class="item-actions">' +
          '<button class="btn btn-light btn-small" data-action="view" data-id="' + event.id + '">View</button>' +
          '<button class="btn btn-light btn-small" data-action="edit" data-id="' + event.id + '">Edit</button>' +
          '<button class="btn btn-danger btn-small" data-action="delete" data-id="' + event.id + '">Delete</button>' +
        "</div></td>" +
      "</tr>"
    );
  }).join("");
}

function openModal(event) {
  hideMessage("form-message");
  editingEventId = event ? event.id : null;
  $("modal-title").textContent = event ? "Edit event" : "New event";
  $("f-title").value = event ? event.title : "";
  $("f-category").value = event ? event.category : categories[0];
  $("f-date").value = event ? event.date : "";
  $("f-time").value = event ? event.time : "";
  $("f-location").value = event ? event.location : "";
  $("f-organizer").value = event ? event.organizer : "";
  $("f-description").value = event ? event.description : "";
  $("f-max").value = event && event.max_attendees ? event.max_attendees : "";
  $("modal").classList.remove("hidden");
}

function closeModal() {
  $("modal").classList.add("hidden");
}

async function viewAttendees(eventId) {
  const event = adminEvents.find(function (e) { return e.id === eventId; });
  const data = await api("/api/admin/events/" + eventId + "/attendees");
  $("attendees-title").textContent = "Attendees: " + event.title;
  $("attendees-total").textContent = "Total attendees: " + data.total;
  $("attendees-table").innerHTML = data.attendees.length === 0
    ? '<tr><td colspan="4" class="muted">No one has RSVP\'d yet.</td></tr>'
    : data.attendees.map(function (a) {
        return "<tr><td>" + esc(a.name) + "</td><td>" + esc(a.student_id) + "</td><td>" +
               esc(a.email) + '</td><td><span class="badge confirmed">' + esc(a.status) + "</span></td></tr>";
      }).join("");
  $("attendees-panel").classList.remove("hidden");
  $("attendees-panel").scrollIntoView({ behavior: "smooth" });
}

function initAdminDashboard() {
  categories.forEach(function (name) {
    $("f-category").innerHTML += '<option value="' + name + '">' + name + "</option>";
  });

  $("new-event-btn").addEventListener("click", function () { openModal(null); });
  $("cancel-modal").addEventListener("click", closeModal);
  $("close-attendees").addEventListener("click", function () {
    $("attendees-panel").classList.add("hidden");
  });

  // One listener for all View / Edit / Delete buttons in the table
  $("events-table").addEventListener("click", async function (e) {
    const action = e.target.dataset.action;
    if (!action) return;
    const eventId = Number(e.target.dataset.id);
    const event = adminEvents.find(function (ev) { return ev.id === eventId; });

    try {
      if (action === "view") {
        await viewAttendees(eventId);
      } else if (action === "edit") {
        openModal(event);
      } else if (action === "delete") {
        if (confirm('Delete "' + event.title + '"? This also removes its RSVPs and cannot be undone.')) {
          await api("/api/admin/events/" + eventId, "DELETE");
          $("attendees-panel").classList.add("hidden");
          await loadAdminDashboard();
          showMessage("success", "Event deleted.");
        }
      }
    } catch (error) {
      showMessage("error", error.message);
    }
  });

  // Save button in the pop-up form: create (POST) or update (PUT)
  $("event-form").addEventListener("submit", async function (e) {
    e.preventDefault();
    const form = {
      title: $("f-title").value,
      category: $("f-category").value,
      date: $("f-date").value,
      time: $("f-time").value,
      location: $("f-location").value,
      organizer: $("f-organizer").value,
      description: $("f-description").value,
      max_attendees: $("f-max").value,
    };
    try {
      if (editingEventId) {
        await api("/api/admin/events/" + editingEventId, "PUT", form);
      } else {
        await api("/api/admin/events", "POST", form);
      }
      closeModal();
      await loadAdminDashboard();
      showMessage("success", editingEventId ? "Event updated." : "Event created.");
    } catch (error) {
      showMessage("error", error.message, "form-message");
    }
  });

  loadAdminDashboard();
}

// ---------------------------------------------------------------
// PART 8: Start the right code for the current page
// ---------------------------------------------------------------

async function start() {
  await loadSession();
  const page = document.body.dataset.page;

  if (page === "home") initHome();
  else if (page === "login") initLogin();
  else if (page === "register") initRegister();
  else if (page === "admin-login") initAdminLogin();
  else if (page === "event") initEventPage();
  else if (page === "student-dashboard") initStudentDashboard();
  else if (page === "admin-dashboard") initAdminDashboard();
}

start();
