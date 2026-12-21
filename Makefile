.DEFAULT_GOAL := help
.PHONY: help check format generate-openapi clean-openapi generate-jsonschema

OPENAPI_SPEC ?= https://api.permit.io/v2/openapi.json

help:
	@echo "Targets: check format generate-openapi clean-openapi generate-jsonschema"

check:
	./gradlew check

format:
	./gradlew format

# Regeneration is manual. Review the output before copying it into the SDK.
generate-openapi:
	openapi-generator generate -i "$(OPENAPI_SPEC)" -g java -o build/generated/openapi \
		-c openapi-config.json

clean-openapi:
	./gradlew cleanOpenApi

generate-jsonschema:
	openapi2jsonschema "$(OPENAPI_SPEC)" -o build/generated/schemas
