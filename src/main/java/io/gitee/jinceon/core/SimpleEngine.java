package io.gitee.jinceon.core;

import io.gitee.jinceon.core.data.*;
import io.gitee.jinceon.core.template.Directive;
import io.gitee.jinceon.core.template.DirectiveParser;
import io.gitee.jinceon.core.template.shape.ForShapeProcessor;
import io.gitee.jinceon.core.template.slide.ForSlideProcessor;
import io.gitee.jinceon.core.template.shape.ShapeProcessor;
import io.gitee.jinceon.core.template.shape.IfShapeProcessor;
import io.gitee.jinceon.core.template.slide.IfSlideProcessor;
import io.gitee.jinceon.core.template.slide.SlideDirectivePipeline;
import io.gitee.jinceon.core.template.slide.SlideProcessor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xslf.usermodel.*;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

@Slf4j
public class SimpleEngine {
    private boolean defaultProcessorsLoaded = false;
    private final List<DataProcessor> dataProcessors = new ArrayList<>();
    private final List<SlideProcessor> slideProcessors = new ArrayList<>();
    private final List<ShapeProcessor> shapeProcessors = new ArrayList<>();
    private DataSource dataSource;
    private final XMLSlideShow presentation;

    public SimpleEngine(String file){
        try {
            this.presentation = new XMLSlideShow(Files.newInputStream(Paths.get(file)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public SimpleEngine(InputStream is){
        try {
            this.presentation = new XMLSlideShow(is);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void save(String outputFile){
        try (OutputStream os = Files.newOutputStream(Paths.get(outputFile))) {
            this.presentation.write(os);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void save(OutputStream os){
        try {
            this.presentation.write(os);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void setDataSource(DataSource dataSource){
        this.dataSource = dataSource;
    }

    private void loadProcessors(){
        if(!this.defaultProcessorsLoaded) {
            this.dataProcessors.add(new ChartDataProcessor());
            this.dataProcessors.add(new FormDataProcessor());
            this.dataProcessors.add(new TableDataProcessor());
            this.dataProcessors.add(new TextDataProcessor());
            this.dataProcessors.add(new ImageDataProcessor());

            this.slideProcessors.add(new IfSlideProcessor());
            this.slideProcessors.add(new ForSlideProcessor());

            this.shapeProcessors.add(new IfShapeProcessor());
            this.shapeProcessors.add(new ForShapeProcessor());

            this.defaultProcessorsLoaded = true;
        }
        this.dataProcessors.sort(Comparator.comparingInt(o -> o.getClass().getAnnotation(Order.class).value()));
        this.slideProcessors.sort(Comparator.comparingInt(o -> o.getClass().getAnnotation(Order.class).value()));
        this.shapeProcessors.sort(Comparator.comparingInt(o -> o.getClass().getAnnotation(Order.class).value()));
    }

    public List<DataProcessor> getDataProcessors(){
        loadProcessors();
        return Collections.unmodifiableList(this.dataProcessors);
    }

    public List<SlideProcessor> getSlideProcessors() {
        loadProcessors();
        return Collections.unmodifiableList(this.slideProcessors);
    }

    public List<ShapeProcessor> getShapeProcessors() {
        loadProcessors();
        return Collections.unmodifiableList(this.shapeProcessors);
    }

    public void addProcessor(Processor processor){
        if(processor instanceof SlideProcessor){
            this.slideProcessors.add((SlideProcessor) processor);
        }else if(processor instanceof ShapeProcessor){
            this.shapeProcessors.add((ShapeProcessor) processor);
        }else if(processor instanceof DataProcessor){
            this.dataProcessors.add((DataProcessor) processor);
        }

    }

    public void process(){
        loadProcessors();
        RenderContext root = RenderContext.of(dataSource);
        Map<XSLFSlide, RenderContext> pageContexts =
                new SlideDirectivePipeline(presentation, this.slideProcessors, root).execute();
        //不能在同一个循环，因为可能发生slide的增删，已经不是同一批幻灯片了
        for(XSLFSlide slide:presentation.getSlides()){
            RenderContext ctx = pageContexts.getOrDefault(slide, root);
            List<XSLFShape> shapes = new ArrayList<>(slide.getShapes());
            for(XSLFShape shape: shapes){
                 String spel = ShapeHelper.getAlternativeText(shape);
                if(DirectiveParser.isDirectiveLine(spel)) {
                    Directive directive = Directive.parse(spel, shape);
                    for (ShapeProcessor shapeProcessor : this.shapeProcessors) {
                        if (shapeProcessor.supports(directive.name())) {
                            Object context = shapeProcessor.parseDirective(directive.expression(), ctx);
                            shapeProcessor.process(shape, context, ctx);
                            break;
                        }
                    }
                }
            }
            // poi 无法隐藏shape。remove后会导致data processor阶段的shape丢失，只能重新一次新的循环
            List<XSLFShape> shapesAfterShapeProcess = slide.getShapes();
            for(XSLFShape shape: shapesAfterShapeProcess) {
                List<XSLFShape> targets = shape instanceof XSLFGroupShape
                        ? getAllShapeInsideGroup(shape)
                        : List.of(shape);
                for (XSLFShape target : targets) {
                    for (DataProcessor dataProcessor : this.dataProcessors) {
                        if (dataProcessor.supports(target)) {
                            dataProcessor.process(target, ctx);
                            break;
                        }
                    }
                }
            }
        }
    }

    private List<XSLFShape> getAllShapeInsideGroup(XSLFShape root) {
        List<XSLFShape> children = new ArrayList<>();
        if (root == null) return children;

        Deque<XSLFShape> stack = new ArrayDeque<>();
        stack.push(root);

        while (!stack.isEmpty()) {
            XSLFShape node = stack.pop();
            if(node instanceof XSLFGroupShape){
                stack.addAll(((XSLFGroupShape) node).getShapes());
            }else{
                children.add(node);
            }
        }
        return children;
    }

}
