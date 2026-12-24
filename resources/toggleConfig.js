// Expand and collapse the configuration table.
//
// No inline handlers (the page's Content-Security-Policy allows none):
// the links are handled here, on the document, since the periodic
// refresh replaces the body and the elements in it.  The choice is a
// stylesheet in the head (expand.css or collapse.css), which the refresh
// keeps.

function removeLink(id) {
  var l = document.getElementById(id);
  if (l)
    l.remove();
}

function addLink(id, href) {
  var l = document.createElement("link");
  l.type = "text/css";
  l.rel = "stylesheet";
  l.href = href;
  l.id = id;
  document.head.appendChild(l);
}

function expand() {
  removeLink("expandConfig");
  removeLink("collapseConfig");
  addLink("expandConfig", "/orchid/resources/expand.css");
}

function collapse() {
  removeLink("expandConfig");
  removeLink("collapseConfig");
  addLink("collapseConfig", "/orchid/resources/collapse.css");
}

document.addEventListener("click", function(e) {
  var a = e.target && e.target.closest ? e.target.closest("#expand, #collapse") : null;
  if (!a)
    return;
  e.preventDefault();
  if (a.id === "expand")
    expand();
  else
    collapse();
});

// collapsed at first
if (!document.getElementById("expandConfig") && !document.getElementById("collapseConfig"))
  collapse();
