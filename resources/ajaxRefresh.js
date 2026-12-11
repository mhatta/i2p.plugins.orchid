setInterval(function() {
	var xhr = new XMLHttpRequest();
	// the same page, with the same query (destinations shown or not)
	xhr.open("GET", window.location.pathname + window.location.search, true);
	xhr.responseType = "text";
	xhr.onreadystatechange = function () {
		if (xhr.readyState==4 && xhr.status==200) {
			document.getElementById("orchid").innerHTML = xhr.responseText;
		}
	}
	xhr.send();
}, 15000);
