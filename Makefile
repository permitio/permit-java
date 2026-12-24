.DEFAULT_GOAL := help
.PHONY: help check format

help:
	@echo "Targets: check format"

check:
	./gradlew check

format:
	./gradlew format
